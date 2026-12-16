package org.hansung.likelion14th.global.jwt;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 인증 필터의 "토큰의 사용자가 아직 있는가" 확인 결과를 짧게 기억한다. 근거는 ADR-0011.
 *
 * <p>존재가 확인된 userId만 TTL 동안 보관하고, 없는 사용자는 보관하지 않아 매번 DB로 확인한다.
 * userId는 서명이 검증된 토큰에서만 오므로 보관 개수는 실제 사용자 수를 넘지 않는다.
 * TTL이 0이면 보관하지 않는다(매 요청 DB 확인, 이전 동작).
 */
@Component
public class UserExistenceCache {
    private final UserRepository users;
    private final long ttlNanos;
    private final LongSupplier nanoClock;
    private final Map<Long, Long> expiresAt = new ConcurrentHashMap<>();
    private final Counter cacheHits;
    private final Counter dbChecks;

    @Autowired
    public UserExistenceCache(UserRepository users, MeterRegistry registry,
            @Value("${app.auth.user-check-cache-ttl:60s}") Duration ttl) {
        this(users, registry, ttl, System::nanoTime);
    }

    UserExistenceCache(UserRepository users, MeterRegistry registry, Duration ttl, LongSupplier nanoClock) {
        if (ttl.isNegative()) throw new IllegalArgumentException("user-check-cache-ttl must not be negative");
        this.users = users;
        this.ttlNanos = ttl.toNanos();
        this.nanoClock = nanoClock;
        this.cacheHits = Counter.builder("auth.user.check").tag("result", "cache_hit")
                .description("JWT 사용자 존재 확인을 메모리에서 처리한 횟수").register(registry);
        this.dbChecks = Counter.builder("auth.user.check").tag("result", "db")
                .description("JWT 사용자 존재 확인을 DB로 처리한 횟수").register(registry);
    }

    public boolean exists(Long userId) {
        if (ttlNanos > 0) {
            Long until = expiresAt.get(userId);
            if (until != null && nanoClock.getAsLong() - until < 0) {
                cacheHits.increment();
                return true;
            }
        }
        dbChecks.increment();
        if (!users.existsById(userId)) {
            expiresAt.remove(userId);
            return false;
        }
        if (ttlNanos > 0) expiresAt.put(userId, nanoClock.getAsLong() + ttlNanos);
        return true;
    }
}
