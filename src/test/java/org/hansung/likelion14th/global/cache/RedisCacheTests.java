package org.hansung.likelion14th.global.cache;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class RedisCacheTests {
    private final InMemoryCacheStore store = new InMemoryCacheStore();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final AtomicLong now = new AtomicLong(1_000);
    private final RedisCache cache = new RedisCache(store, registry, "likelion14:test", 3, Duration.ofSeconds(10), now::get);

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
        assertThatCode(() -> cache.set("k", "v", Duration.ofSeconds(1))).doesNotThrowAnyException();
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

    @DisplayName("무효화는 차단기가 열려 있어도 시도한다")
    @Test
    void deleteIgnoresOpenCircuit() {
        // given
        store.values.put("k", "old");
        store.failing = true;
        for (int i = 0; i < 3; i++) cache.get("other");
        store.failing = false;
        // when
        boolean deleted = cache.delete("k");
        // then
        assertThat(deleted).isTrue();
        assertThat(store.values).doesNotContainKey("k");
    }
}
