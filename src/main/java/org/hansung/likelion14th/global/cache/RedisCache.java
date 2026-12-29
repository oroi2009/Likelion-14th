package org.hansung.likelion14th.global.cache;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.hansung.likelion14th.global.cache.RedisCircuitBreaker.Op;
import org.hansung.likelion14th.global.cache.RedisCircuitBreaker.Permit;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 캐시용 Redis 접근. 어떤 실패도 호출한 쪽으로 예외를 던지지 않는다. 근거는 ADR-0012 "Redis 장애 처리".
 *
 * <ul>
 *   <li>읽기 실패·건너뜀은 {@link Lookup#unavailable()}로 알린다. 호출한 쪽은 DB로 확인하고 이번 요청에서는 쓰지 않는다</li>
 *   <li>쓰기·삭제 실패는 삼키고 false를 돌려준다. 지표 {@code cache_redis_failure_total{command}}와 차단기에 반영한다</li>
 * </ul>
 */
@Slf4j
@Component
public class RedisCache {
    private final CacheStore store;
    private final RedisCircuitBreaker breaker;
    private final String keyPrefix;
    private final MeterRegistry registry;
    private final Map<String, Counter> failures = new ConcurrentHashMap<>();

    @Autowired
    public RedisCache(CacheStore store, MeterRegistry registry,
            @Value("${app.cache.redis.key-prefix}") String keyPrefix,
            @Value("${app.cache.redis.breaker.failure-threshold:5}") int failureThreshold,
            @Value("${app.cache.redis.breaker.open-duration:10s}") Duration openDuration) {
        this(store, registry, keyPrefix, failureThreshold, openDuration, System::nanoTime);
    }

    public RedisCache(CacheStore store, MeterRegistry registry, String keyPrefix,
            int failureThreshold, Duration openDuration, LongSupplier nanoClock) {
        if (keyPrefix == null || keyPrefix.isBlank()) throw new IllegalArgumentException("key-prefix must not be blank");
        this.store = store;
        this.breaker = new RedisCircuitBreaker(failureThreshold, openDuration, nanoClock);
        this.keyPrefix = keyPrefix;
        this.registry = registry;
        Gauge.builder("cache.redis.circuit.open", breaker, b -> b.isOpen() ? 1 : 0)
                .description("Redis 캐시 차단기가 닫히지 않아(장애 또는 시작 후 첫 연결 전) DB만 쓰는 중이면 1").register(registry);
    }

    /** 환경 접두사를 붙인 전체 키. 예: likelion14:prod + auth:v1:user:7 */
    public String key(String suffix) {
        return keyPrefix + ":" + suffix;
    }

    public Lookup get(String key) {
        var permit = breaker.tryAcquire();
        if (permit == Permit.DENIED) return Lookup.skipped();
        boolean done = false;
        try {
            var value = store.get(key);
            breaker.onSuccess(permit, Op.READ);
            done = true;
            return value.map(Lookup::hit).orElseGet(Lookup::miss);
        } catch (RuntimeException exception) {
            fail(permit, Op.READ, "get", exception);
            done = true;
            log.debug("Redis GET failed: {}", exception.toString());
            return Lookup.error();
        } finally {
            if (!done) breaker.onFailure(permit, Op.READ, new IllegalStateException("aborted"));
        }
    }

    /** 실패해도 예외를 던지지 않는다. 쓰지 못했으면 false. */
    public boolean set(String key, String value, Duration ttl) {
        return write("set", () -> store.set(key, value, ttl));
    }

    /**
     * 무효화. 차단기가 열려 있으면 시도하지 않는다(응답 없는 Redis를 기다려 원래 요청을 늦추지 않는다).
     * 지우지 못하면 false. 이때 옛 값은 TTL까지 남는다.
     */
    public boolean delete(String key) {
        boolean deleted = write("del", () -> store.delete(key));
        if (!deleted) log.warn("Redis DEL not applied; stale value may remain until TTL: key={}", key);
        return deleted;
    }

    private boolean write(String command, Runnable action) {
        var permit = breaker.tryAcquire();
        if (permit == Permit.DENIED) return false;
        boolean done = false;
        try {
            action.run();
            breaker.onSuccess(permit, Op.WRITE);
            done = true;
            return true;
        } catch (RuntimeException exception) {
            fail(permit, Op.WRITE, command, exception);
            done = true;
            log.debug("Redis {} failed: {}", command.toUpperCase(), exception.toString());
            return false;
        } finally {
            if (!done) breaker.onFailure(permit, Op.WRITE, new IllegalStateException("aborted"));
        }
    }

    private void fail(Permit permit, Op op, String command, RuntimeException exception) {
        breaker.onFailure(permit, op, exception);
        failures.computeIfAbsent(command, c -> Counter.builder("cache.redis.failure").tag("command", c)
                .description("Redis 캐시 명령 실패 횟수(get, set, del)").register(registry)).increment();
    }

    public record Lookup(Status status, String value) {
        static Lookup hit(String value) { return new Lookup(Status.HIT, value); }
        static Lookup miss() { return new Lookup(Status.MISS, null); }
        static Lookup error() { return new Lookup(Status.ERROR, null); }
        static Lookup skipped() { return new Lookup(Status.SKIPPED, null); }

        /** Redis를 쓸 수 없었다(실패 또는 차단기). 이번 요청에서는 쓰기를 하지 않는다. */
        public boolean unavailable() {
            return status == Status.ERROR || status == Status.SKIPPED;
        }
    }

    public enum Status { HIT, MISS, ERROR, SKIPPED }
}
