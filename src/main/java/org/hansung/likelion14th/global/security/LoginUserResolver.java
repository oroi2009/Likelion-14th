package org.hansung.likelion14th.global.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.cache.RedisCache;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 토큰의 userId로 {@link LoginUser}(계정 존재 + 프로필 역할)를 찾는다. 근거는 ADR-0012(ADR-0011을 확장).
 *
 * <p>{@code app.cache.auth.mode}
 * <ul>
 *   <li>{@code db}: 매번 DB(users LEFT JOIN members, SQL 하나)</li>
 *   <li>{@code local}: 앱 메모리에 TTL 동안 보관(서버마다 따로)</li>
 *   <li>{@code redis}: Redis에 TTL 동안 보관. Redis를 쓸 수 없으면 DB로 확인한다(통과시키지 않는다)</li>
 * </ul>
 * 프로필까지 있는 사용자만 보관한다. 없는 계정·프로필 등록 전 계정은 매번 DB로 확인하므로,
 * 프로필 등록 직후 옛 상태가 남지 않는다. TTL이 0이면 모드와 관계없이 매번 DB다.
 */
@Slf4j
@Component
public class LoginUserResolver {
    private static final String METRIC = "auth.user.check";

    public enum Mode { DB, LOCAL, REDIS }

    private final UserRepository users;
    private final RedisCache redis;
    private final ObjectMapper json;
    private final MeterRegistry registry;
    private final Mode mode;
    private final Duration ttl;
    private final LongSupplier nanoClock;
    private final Map<Long, Local> local = new ConcurrentHashMap<>();
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();

    @Autowired
    public LoginUserResolver(UserRepository users, RedisCache redis, ObjectMapper json, MeterRegistry registry,
            @Value("${app.cache.auth.mode:local}") String mode,
            @Value("${app.auth.user-check-cache-ttl:60s}") Duration ttl) {
        this(users, redis, json, registry, parse(mode), ttl, System::nanoTime);
    }

    LoginUserResolver(UserRepository users, RedisCache redis, ObjectMapper json, MeterRegistry registry,
            Mode mode, Duration ttl, LongSupplier nanoClock) {
        if (ttl.isNegative()) throw new IllegalArgumentException("user-check-cache-ttl must not be negative");
        this.users = users;
        this.redis = redis;
        this.json = json;
        this.registry = registry;
        this.mode = ttl.isZero() ? Mode.DB : mode;
        this.ttl = ttl;
        this.nanoClock = nanoClock;
        // 키 접두사도 남긴다. redis 모드에서 CACHE_KEY_PREFIX를 빠뜨리면 기본값(likelion14:local)이 보인다.
        log.info("Auth user cache mode={} ttl={} key={}", this.mode.name().toLowerCase(Locale.ROOT), ttl,
                this.mode == Mode.REDIS ? redis.key("auth:v1:user:{userId}") : "-");
    }

    private static Mode parse(String mode) {
        try {
            return Mode.valueOf(mode.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("app.cache.auth.mode must be db, local or redis: " + mode, exception);
        }
    }

    /** 계정이 없으면 비어 있다(401). */
    public Optional<LoginUser> resolve(Long userId) {
        return switch (mode) {
            case DB -> load(userId, "none");
            case LOCAL -> resolveLocal(userId);
            case REDIS -> resolveRedis(userId);
        };
    }

    /**
     * 보관한 정보를 지운다. 트랜잭션 안이면 커밋된 뒤에 지운다(커밋 전에 지우면 동시 요청이 옛 DB를 읽어 다시 채울 수 있다).
     * 실패해도 예외를 던지지 않는다. 캐시 때문에 원래 작업을 되돌리지 않는다.
     */
    public void evictAfterCommit(Long userId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evict(userId);
                }
            });
        } else {
            evict(userId);
        }
    }

    void evict(Long userId) {
        try {
            local.remove(userId);
            if (mode == Mode.REDIS && !redis.delete(key(userId))) count("redis", "evict_error");
        } catch (RuntimeException exception) {
            count("redis", "evict_error");
            log.warn("Auth cache evict failed: userId={}, cause={}", userId, exception.toString());
        }
    }

    private Optional<LoginUser> resolveLocal(Long userId) {
        Local cached = local.get(userId);
        if (cached != null && nanoClock.getAsLong() - cached.expiresAt() < 0) {
            count("local", "cache_hit");
            return Optional.of(cached.user());
        }
        var loaded = load(userId, "local");
        if (loaded.filter(LoginUser::hasProfile).isPresent()) {
            local.put(userId, new Local(loaded.get(), nanoClock.getAsLong() + ttl.toNanos()));
        } else {
            local.remove(userId);
        }
        return loaded;
    }

    private Optional<LoginUser> resolveRedis(Long userId) {
        String key = key(userId);
        var lookup = redis.get(key);
        switch (lookup.status()) {
            case HIT -> {
                var decoded = decode(userId, lookup.value());
                if (decoded.isPresent()) {
                    count("redis", "cache_hit");
                    return decoded;
                }
                count("redis", "decode_error");
            }
            case ERROR -> count("redis", "redis_error");
            case SKIPPED -> count("redis", "skipped");
            case MISS -> count("redis", "miss");
        }
        var loaded = load(userId, "redis");
        // 읽기가 실패했으면 쓰기도 하지 않는다(timeout이 두 번 쌓이지 않게).
        if (lookup.unavailable()) return loaded;
        if (loaded.filter(LoginUser::hasProfile).isPresent()) {
            redis.set(key, encode(loaded.get()), ttl);
        } else if (lookup.status() == RedisCache.Status.HIT) {
            // 읽을 수 없는 값을 덮어쓸 새 값이 없다(계정·프로필 없음). 남겨 두면 TTL까지 매번 decode_error가 난다.
            redis.delete(key);
        }
        return loaded;
    }

    private Optional<LoginUser> load(Long userId, String store) {
        count(store, "db");
        return users.findLoginUser(userId);
    }

    private String key(Long userId) {
        return redis.key("auth:v1:user:" + userId);
    }

    /** 역할은 enum 이름으로 저장한다(MemberRole의 JSON 표현은 한글 표시명이라 되읽을 수 없다). */
    private String encode(LoginUser user) {
        try {
            return json.writeValueAsString(new Cached(user.memberId(), user.role().name()));
        } catch (Exception exception) {
            throw new IllegalStateException("cannot encode auth cache value", exception);
        }
    }

    private Optional<LoginUser> decode(Long userId, String value) {
        try {
            var cached = json.readValue(value, Cached.class);
            if (cached.memberId() == null || cached.memberId() <= 0 || cached.role() == null) return Optional.empty();
            return Optional.of(new LoginUser(userId, cached.memberId(), MemberRole.valueOf(cached.role())));
        } catch (Exception exception) {
            log.debug("Auth cache value unreadable: userId={}, cause={}", userId, exception.toString());
            return Optional.empty();
        }
    }

    private void count(String store, String result) {
        counters.computeIfAbsent(store + ":" + result, ignored -> Counter.builder(METRIC)
                .tag("store", store).tag("result", result)
                .description("JWT 사용자 확인 결과(cache_hit, miss, db, redis_error, decode_error, skipped, evict_error)")
                .register(registry)).increment();
    }

    private record Local(LoginUser user, long expiresAt) {}

    record Cached(Long memberId, String role) {}
}
