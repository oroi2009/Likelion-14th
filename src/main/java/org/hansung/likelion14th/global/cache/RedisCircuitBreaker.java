package org.hansung.likelion14th.global.cache;

import lombok.extern.slf4j.Slf4j;
import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * Redis 실패가 이어지면 잠시 Redis를 건너뛴다. 근거는 ADR-0012 "Redis 장애 처리".
 *
 * <ul>
 *   <li>닫힘: 모두 통과. 읽기 또는 쓰기의 연속 실패가 기준에 닿으면 열린다. 읽기·쓰기를 따로 세므로
 *       읽기는 되고 쓰기만 실패하는 장애(OOM, READONLY 등)에서도 열린다</li>
 *   <li>열림: 모두 거절. 열린 시간이 지나면 한 요청에만 시험 허가({@link Permit#PROBE})를 준다</li>
 *   <li>시험 중: 다른 요청은 거절. 시험 결과만 상태를 바꾼다(성공 → 닫힘, 실패 → 다시 열림)</li>
 * </ul>
 * <p><b>시작은 열림(시간 지남) 상태다.</b> 첫 요청 하나만 Redis에 연결해 보고, 성공해야 닫힌다.
 * 아직 연결이 없을 때 Redis가 응답하지 않으면, 모든 요청이 연결 생성 잠금 앞에 줄을 서서 각자 connect-timeout을
 * 기다린다(측정: 동시 50건 최대 10.3초). 연결이 한 번 생기면 Lettuce가 뒤에서 재연결하고 끊긴 동안 명령은 바로 실패한다.
 *
 * <p>상태 전이는 모두 짧은 synchronized 안에서 한다. Redis 호출(I/O)은 잠금 밖에서 한다.
 * 허가를 받은 호출은 반드시 {@link #onSuccess}·{@link #onFailure} 중 하나로 끝내야 한다.
 */
@Slf4j
final class RedisCircuitBreaker {
    enum Permit { DENIED, NORMAL, PROBE }

    enum Op { READ, WRITE }

    private enum State { CLOSED, OPEN, PROBING }

    private final int failureThreshold;
    private final long openNanos;
    private final LongSupplier nanoClock;
    private State state = State.OPEN;
    private long openUntil;
    private int readFailures;
    private int writeFailures;

    RedisCircuitBreaker(int failureThreshold, Duration openDuration, LongSupplier nanoClock) {
        if (failureThreshold < 1) throw new IllegalArgumentException("failure-threshold must be at least 1");
        if (openDuration.isNegative() || openDuration.isZero())
            throw new IllegalArgumentException("open-duration must be positive");
        this.failureThreshold = failureThreshold;
        this.openNanos = openDuration.toNanos();
        this.nanoClock = nanoClock;
        this.openUntil = nanoClock.getAsLong();
    }

    synchronized Permit tryAcquire() {
        return switch (state) {
            case CLOSED -> Permit.NORMAL;
            case PROBING -> Permit.DENIED;
            case OPEN -> {
                if (nanoClock.getAsLong() - openUntil < 0) yield Permit.DENIED;
                state = State.PROBING;
                yield Permit.PROBE;
            }
        };
    }

    synchronized void onSuccess(Permit permit, Op op) {
        if (permit == Permit.PROBE) {
            state = State.CLOSED;
            readFailures = 0;
            writeFailures = 0;
            log.info("Redis cache circuit closed: probe succeeded");
        } else if (permit == Permit.NORMAL && state == State.CLOSED) {
            if (op == Op.READ) readFailures = 0; else writeFailures = 0;
        }
        // 열린 뒤에 끝난 이전 요청(NORMAL)의 결과는 상태를 바꾸지 않는다.
    }

    synchronized void onFailure(Permit permit, Op op, Throwable cause) {
        if (permit == Permit.PROBE) {
            open();
            log.warn("Redis cache probe failed; skipping Redis for another {} ms: {}", openNanos / 1_000_000, cause.toString());
            return;
        }
        if (permit != Permit.NORMAL || state != State.CLOSED) return;
        int failures = op == Op.READ ? ++readFailures : ++writeFailures;
        if (failures >= failureThreshold) {
            open();
            log.warn("Redis cache circuit opened after {} consecutive {} failures; using DB only for {} ms: {}",
                    failureThreshold, op.name().toLowerCase(), openNanos / 1_000_000, cause.toString());
        }
    }

    private void open() {
        state = State.OPEN;
        openUntil = nanoClock.getAsLong() + openNanos;
        readFailures = 0;
        writeFailures = 0;
    }

    synchronized boolean isOpen() {
        return state != State.CLOSED;
    }
}
