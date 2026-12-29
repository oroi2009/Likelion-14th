package org.hansung.likelion14th.global.cache;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.assertThat;

class RedisCacheTests {
    private final InMemoryCacheStore store = new InMemoryCacheStore();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final AtomicLong now = new AtomicLong(1_000);
    private final RedisCache cache = new RedisCache(store, registry, "likelion14:test", 3, Duration.ofSeconds(10), now::get);

    @org.junit.jupiter.api.BeforeEach
    void connect() {
        // 차단기는 첫 연결 시험이 성공해야 닫힌다
        cache.get("warmup");
        store.calls = 0;
    }

    @DisplayName("시작 직후에는 첫 요청 하나만 Redis를 부르고, 성공하기 전까지 다른 요청은 건너뛴다")
    @Test
    void startsWithSingleConnectionProbe() {
        // given
        var fresh = new InMemoryCacheStore();
        var started = new RedisCache(fresh, new SimpleMeterRegistry(), "p", 3, Duration.ofSeconds(10), now::get);
        fresh.failing = true;
        // when: 첫 요청(시험)이 실패하면 다른 요청은 Redis를 부르지 않는다
        var first = started.get("k");
        var second = started.get("k");
        // then
        assertThat(first.status()).isEqualTo(RedisCache.Status.ERROR);
        assertThat(second.status()).isEqualTo(RedisCache.Status.SKIPPED);
        assertThat(fresh.calls).isEqualTo(1);
    }

    private double circuitOpen() {
        return registry.get("cache.redis.circuit.open").gauge().value();
    }

    @DisplayName("값이 있으면 HIT, 없으면 MISS이고 키에 환경 접두사가 붙는다")
    @Test
    void hitAndMiss() {
        // given
        String key = cache.key("auth:v1:user:7");
        cache.set(key, "v", Duration.ofSeconds(60));
        // when
        var hit = cache.get(key);
        var miss = cache.get(cache.key("auth:v1:user:8"));
        // then
        assertThat(key).isEqualTo("likelion14:test:auth:v1:user:7");
        assertThat(hit.status()).isEqualTo(RedisCache.Status.HIT);
        assertThat(hit.value()).isEqualTo("v");
        assertThat(miss.status()).isEqualTo(RedisCache.Status.MISS);
        assertThat(store.ttls.get(key)).isEqualTo(Duration.ofSeconds(60));
    }

    @DisplayName("실패는 예외 대신 ERROR로 알리고, 쓰기 실패는 삼킨다")
    @Test
    void failuresDoNotThrow() {
        // given
        store.failing = true;
        // when
        var lookup = cache.get("k");
        // then
        assertThat(lookup.status()).isEqualTo(RedisCache.Status.ERROR);
        assertThat(lookup.unavailable()).isTrue();
        assertThat(cache.set("k", "v", Duration.ofSeconds(1))).isFalse();
        assertThat(cache.delete("k")).isFalse();
    }

    @DisplayName("연속 실패가 기준에 닿으면 Redis를 부르지 않고 건너뛴다")
    @Test
    void opensAfterConsecutiveFailures() {
        // given
        store.failing = true;
        for (int i = 0; i < 3; i++) cache.get("k");
        int callsWhenOpened = store.calls;
        // when
        var skipped = cache.get("k");
        cache.set("k", "v", Duration.ofSeconds(1));
        // then
        assertThat(skipped.status()).isEqualTo(RedisCache.Status.SKIPPED);
        assertThat(skipped.unavailable()).isTrue();
        assertThat(store.calls).isEqualTo(callsWhenOpened);
        assertThat(circuitOpen()).isEqualTo(1);
    }

    @DisplayName("성공이 끼면 연속 실패 횟수가 초기화된다")
    @Test
    void successResetsFailureCount() {
        // given
        store.failing = true;
        cache.get("k"); cache.get("k");
        store.failing = false;
        cache.get("k");
        store.failing = true;
        cache.get("k"); cache.get("k");
        // when
        var lookup = cache.get("k");
        // then: 3번째 연속 실패로 이제야 열린다(이번 호출은 실제로 Redis를 불렀다)
        assertThat(lookup.status()).isEqualTo(RedisCache.Status.ERROR);
        assertThat(cache.get("k").status()).isEqualTo(RedisCache.Status.SKIPPED);
    }

    @DisplayName("열린 시간이 지나면 한 요청만 시험으로 보내고, 성공하면 다시 쓴다")
    @Test
    void probesOnceThenCloses() {
        // given
        store.failing = true;
        for (int i = 0; i < 3; i++) cache.get("k");
        now.addAndGet(Duration.ofSeconds(10).toNanos());
        store.failing = false;
        // when
        var probe = cache.get("k");
        var next = cache.get("k");
        // then
        assertThat(probe.status()).isEqualTo(RedisCache.Status.MISS);
        assertThat(next.status()).isEqualTo(RedisCache.Status.MISS);
        assertThat(circuitOpen()).isZero();
    }

    @DisplayName("시험 요청이 실패하면 다시 열린 시간만큼 건너뛴다")
    @Test
    void failedProbeReopens() {
        // given
        store.failing = true;
        for (int i = 0; i < 3; i++) cache.get("k");
        now.addAndGet(Duration.ofSeconds(10).toNanos());
        // when
        var probe = cache.get("k");
        var afterProbe = cache.get("k");
        now.addAndGet(Duration.ofSeconds(9).toNanos());
        var stillOpen = cache.get("k");
        // then
        assertThat(probe.status()).isEqualTo(RedisCache.Status.ERROR);
        assertThat(afterProbe.status()).isEqualTo(RedisCache.Status.SKIPPED);
        assertThat(stillOpen.status()).isEqualTo(RedisCache.Status.SKIPPED);
    }

    @DisplayName("시험 요청이 진행 중이면 다른 요청은 건너뛴다")
    @Test
    void onlyOneProbeAtATime() {
        // given: 시험 요청이 GET 도중 다른 요청이 들어온다
        var concurrent = new RedisCache.Lookup[1];
        var slowStore = new InMemoryCacheStore() {
            RedisCache self;
            @Override
            public java.util.Optional<String> get(String key) {
                if (!failing && concurrent[0] == null) concurrent[0] = self.get(key);
                return super.get(key);
            }
        };
        var guarded = new RedisCache(slowStore, new SimpleMeterRegistry(), "p", 1, Duration.ofSeconds(1), now::get);
        slowStore.self = guarded;
        concurrent[0] = RedisCache.Lookup.miss();
        guarded.get("warmup");
        concurrent[0] = null;
        slowStore.failing = true;
        guarded.get("k");
        now.addAndGet(Duration.ofSeconds(1).toNanos());
        slowStore.failing = false;
        // when
        var probe = guarded.get("k");
        // then
        assertThat(probe.status()).isEqualTo(RedisCache.Status.MISS);
        assertThat(concurrent[0].status()).isEqualTo(RedisCache.Status.SKIPPED);
    }

    @DisplayName("차단기가 열려 있으면 무효화도 시도하지 않고 false를 돌려준다")
    @Test
    void deleteRespectsOpenCircuit() {
        // given
        store.values.put("k", "old");
        store.failing = true;
        for (int i = 0; i < 3; i++) cache.get("other");
        store.failing = false;
        int calls = store.calls;
        // when
        boolean deleted = cache.delete("k");
        // then
        assertThat(deleted).isFalse();
        assertThat(store.calls).isEqualTo(calls);
    }

    @DisplayName("읽기는 되고 쓰기만 실패하는 장애에서도 차단기가 열린다")
    @Test
    void writeOnlyFailureOpensCircuit() {
        // given: GET 성공(MISS) → SET 실패가 반복된다 (예: OOM, READONLY)
        store.failingWrites = true;
        // when
        for (int i = 0; i < 3; i++) {
            cache.get("k");
            assertThat(cache.set("k", "v", Duration.ofSeconds(1))).isFalse();
        }
        // then
        assertThat(cache.get("k").status()).isEqualTo(RedisCache.Status.SKIPPED);
        assertThat(registry.get("cache.redis.failure").tag("command", "set").counter().count()).isEqualTo(3);
    }

    @DisplayName("열리기 전에 시작한 요청의 결과는 열린 차단기를 바꾸지 않는다")
    @Test
    void staleResultsDoNotChangeOpenCircuit() {
        // given: 요청 A가 Redis를 부르는 사이 다른 요청들의 실패로 차단기가 열린다
        var breaker = new RedisCircuitBreaker(1, Duration.ofSeconds(10), now::get);
        breaker.onSuccess(breaker.tryAcquire(), RedisCircuitBreaker.Op.READ);
        var stale = breaker.tryAcquire();
        breaker.onFailure(breaker.tryAcquire(), RedisCircuitBreaker.Op.READ, new IllegalStateException());
        // when: A가 늦게 성공한다
        breaker.onSuccess(stale, RedisCircuitBreaker.Op.READ);
        // then: 여전히 열려 있고, 열린 시간도 늘지 않는다
        assertThat(breaker.isOpen()).isTrue();
        breaker.onFailure(stale, RedisCircuitBreaker.Op.READ, new IllegalStateException());
        now.addAndGet(Duration.ofSeconds(10).toNanos());
        assertThat(breaker.tryAcquire()).isEqualTo(RedisCircuitBreaker.Permit.PROBE);
    }

    @DisplayName("시험 요청이 성공한 직후 늦게 도착한 요청이 시험 상태를 남기지 않는다(교차 검증 시나리오)")
    @Test
    void probeSuccessThenLateAcquireStaysHealthy() {
        // given: 시험 요청 A 진행 중, B는 거절된다
        var breaker = new RedisCircuitBreaker(2, Duration.ofSeconds(10), now::get);
        breaker.onSuccess(breaker.tryAcquire(), RedisCircuitBreaker.Op.READ);
        breaker.onFailure(breaker.tryAcquire(), RedisCircuitBreaker.Op.READ, new IllegalStateException());
        breaker.onFailure(breaker.tryAcquire(), RedisCircuitBreaker.Op.READ, new IllegalStateException());
        now.addAndGet(Duration.ofSeconds(10).toNanos());
        var probe = breaker.tryAcquire();
        var duringProbe = breaker.tryAcquire();
        breaker.onSuccess(probe, RedisCircuitBreaker.Op.READ);
        // when: 다시 장애가 나서 열리고 시간이 지난다
        breaker.onFailure(breaker.tryAcquire(), RedisCircuitBreaker.Op.READ, new IllegalStateException());
        breaker.onFailure(breaker.tryAcquire(), RedisCircuitBreaker.Op.READ, new IllegalStateException());
        now.addAndGet(Duration.ofSeconds(10).toNanos());
        // then: 다시 시험 요청을 받을 수 있다(영구 열림에 갇히지 않음)
        assertThat(probe).isEqualTo(RedisCircuitBreaker.Permit.PROBE);
        assertThat(duringProbe).isEqualTo(RedisCircuitBreaker.Permit.DENIED);
        assertThat(breaker.tryAcquire()).isEqualTo(RedisCircuitBreaker.Permit.PROBE);
    }

    @DisplayName("시험 요청 중 Error가 나도 시험 상태가 풀려 다음 시험을 할 수 있다")
    @Test
    void errorDuringProbeReleasesProbe() {
        // given
        var erroring = new InMemoryCacheStore() {
            volatile boolean error;
            @Override
            public java.util.Optional<String> get(String key) {
                if (error) throw new StackOverflowError("test");
                return super.get(key);
            }
        };
        var guarded = new RedisCache(erroring, new SimpleMeterRegistry(), "p", 1, Duration.ofSeconds(10), now::get);
        guarded.get("warmup");
        erroring.failing = true;
        guarded.get("k");
        now.addAndGet(Duration.ofSeconds(10).toNanos());
        erroring.failing = false;
        erroring.error = true;
        // when
        try { guarded.get("k"); } catch (StackOverflowError expected) { /* 그대로 전파된다 */ }
        erroring.error = false;
        now.addAndGet(Duration.ofSeconds(10).toNanos());
        // then
        assertThat(guarded.get("k").status()).isEqualTo(RedisCache.Status.MISS);
    }
}
