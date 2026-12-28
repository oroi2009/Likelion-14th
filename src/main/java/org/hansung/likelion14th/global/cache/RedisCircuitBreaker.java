package org.hansung.likelion14th.global.cache;

import lombok.extern.slf4j.Slf4j;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * Redis 실패가 이어지면 잠시 Redis를 건너뛴다. 근거는 ADR-0012 "Redis 장애 처리".
 *
 * <p>연속 실패가 기준에 닿으면 열린다(건너뜀). 열린 시간이 지나면 요청 하나만 시험으로 보낸다.
 * 시험이 성공하면 닫히고, 실패하면 다시 열린다. 인증·프로젝트 캐시가 같은 차단기를 쓴다.
 */
@Slf4j
final class RedisCircuitBreaker {
    private final int failureThreshold;
    private final long openNanos;
    private final LongSupplier nanoClock;
    private final AtomicInteger failures = new AtomicInteger();
    private final AtomicBoolean probing = new AtomicBoolean();
    private volatile long openUntil;
    private volatile boolean open;

    RedisCircuitBreaker(int failureThreshold, Duration openDuration, LongSupplier nanoClock) {
        if (failureThreshold < 1) throw new IllegalArgumentException("failure-threshold must be at least 1");
        if (openDuration.isNegative() || openDuration.isZero())
            throw new IllegalArgumentException("open-duration must be positive");
        this.failureThreshold = failureThreshold;
        this.openNanos = openDuration.toNanos();
        this.nanoClock = nanoClock;
    }

    /** Redis를 불러도 되는가. 열려 있으면 시간이 지난 뒤 한 요청에만 true를 준다. */
    boolean tryAcquire() {
        if (!open) return true;
        if (nanoClock.getAsLong() - openUntil < 0) return false;
        return probing.compareAndSet(false, true);
    }

    void onSuccess() {
        failures.set(0);
        if (open) {
            open = false;
            probing.set(false);
            log.info("Redis cache circuit closed: Redis responded again");
        }
    }

    void onFailure(RuntimeException cause) {
        if (open) {
            // 시험 요청이 실패했다. 다시 기다린다.
            openUntil = nanoClock.getAsLong() + openNanos;
            probing.set(false);
            return;
        }
        if (failures.incrementAndGet() >= failureThreshold) {
            openUntil = nanoClock.getAsLong() + openNanos;
            open = true;
            failures.set(0);
            log.warn("Redis cache circuit opened after {} consecutive failures; using DB only for {} ms: {}",
                    failureThreshold, openNanos / 1_000_000, cause.toString());
        }
    }

    boolean isOpen() {
        return open;
    }
}
