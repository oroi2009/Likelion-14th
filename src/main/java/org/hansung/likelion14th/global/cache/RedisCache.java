package org.hansung.likelion14th.global.cache;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * 캐시용 Redis 접근. 어떤 실패도 호출한 쪽으로 예외를 던지지 않는다. 근거는 ADR-0012 "Redis 장애 처리".
 *
 * <ul>
 *   <li>읽기 실패·건너뜀은 {@link Lookup#unavailable()}로 알린다. 호출한 쪽은 DB로 확인하고 이번 요청에서는 쓰지 않는다</li>
 *   <li>쓰기·삭제 실패는 삼키고 로그와 차단기에만 반영한다</li>
 * </ul>
 */
@Slf4j
@Component
public class RedisCache {
    private final CacheStore store;
    private final RedisCircuitBreaker breaker;
    private final String keyPrefix;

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
        Gauge.builder("cache.redis.circuit.open", breaker, b -> b.isOpen() ? 1 : 0)
                .description("Redis 캐시 차단기가 열려 DB만 쓰는 중이면 1").register(registry);
    }

    /** 환경 접두사를 붙인 전체 키. 예: likelion14:prod + auth:v1:user:7 */
    public String key(String suffix) {
        return keyPrefix + ":" + suffix;
    }

    public Lookup get(String key) {
        if (!breaker.tryAcquire()) return Lookup.skipped();
        try {
            var value = store.get(key);
            breaker.onSuccess();
            return value.map(Lookup::hit).orElseGet(Lookup::miss);
        } catch (RuntimeException exception) {
            breaker.onFailure(exception);
            log.debug("Redis GET failed: {}", exception.toString());
            return Lookup.error();
        }
    }

    public void set(String key, String value, Duration ttl) {
        if (!breaker.tryAcquire()) return;
        try {
            store.set(key, value, ttl);
            breaker.onSuccess();
        } catch (RuntimeException exception) {
            breaker.onFailure(exception);
            log.debug("Redis SET failed: {}", exception.toString());
        }
    }

    /** 무효화. 차단기가 열려 있어도 시도한다(지울 기회를 놓치면 TTL까지 옛 값이 남는다). 실패는 false. */
    public boolean delete(String key) {
        try {
            store.delete(key);
            breaker.onSuccess();
            return true;
        } catch (RuntimeException exception) {
            breaker.onFailure(exception);
            log.warn("Redis DEL failed; stale value may remain until TTL: key={}, cause={}", key, exception.toString());
            return false;
        }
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
