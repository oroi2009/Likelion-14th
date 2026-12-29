package org.hansung.likelion14th.global.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.cache.InMemoryCacheStore;
import org.hansung.likelion14th.global.cache.RedisCache;
import org.hansung.likelion14th.global.security.LoginUserResolver.Mode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class LoginUserResolverTests {
    private static final String KEY = "likelion14:test:auth:v1:user:7";
    private static final LoginUser OB = new LoginUser(7L, 12L, MemberRole.OB);
    private static final LoginUser NO_PROFILE = new LoginUser(7L, null, null);

    private final UserRepository users = mock(UserRepository.class);
    private final InMemoryCacheStore store = new InMemoryCacheStore();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final AtomicLong now = new AtomicLong(1_000);
    private final RedisCache redis = new RedisCache(store, registry, "likelion14:test", 5, Duration.ofSeconds(10), now::get);

    private LoginUserResolver resolver(Mode mode, Duration ttl) {
        return new LoginUserResolver(users, redis, new ObjectMapper(), registry, mode, ttl, now::get);
    }

    private double count(String store, String result) {
        var counter = registry.find("auth.user.check").tag("store", store).tag("result", result).counter();
        return counter == null ? 0 : counter.count();
    }

    @org.junit.jupiter.api.BeforeEach
    void connect() {
        // 차단기는 첫 연결 시험이 성공해야 닫힌다
        redis.get("warmup");
        store.calls = 0;
    }

    @AfterEach
    void clearTransaction() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.clearSynchronization();
    }

    @DisplayName("redis: 처음은 DB에서 읽어 역할 이름으로 저장하고, 다음은 DB 없이 Redis에서 읽는다")
    @Test
    void redisMissThenHit() {
        // given
        when(users.findLoginUser(7L)).thenReturn(Optional.of(OB));
        var resolver = resolver(Mode.REDIS, Duration.ofSeconds(60));
        // when
        var first = resolver.resolve(7L);
        var second = resolver.resolve(7L);
        // then
        assertThat(first).contains(OB);
        assertThat(second).contains(OB);
        verify(users, times(1)).findLoginUser(7L);
        assertThat(store.values.get(KEY)).isEqualTo("{\"memberId\":12,\"role\":\"OB\"}");
        assertThat(store.ttls.get(KEY)).isEqualTo(Duration.ofSeconds(60));
        assertThat(count("redis", "cache_hit")).isEqualTo(1);
        assertThat(count("redis", "db")).isEqualTo(1);
    }

    @DisplayName("프로필 등록 전 계정과 없는 계정은 보관하지 않고 매번 DB로 확인한다")
    @Test
    void keepsOnlyUsersWithProfile() {
        // given
        when(users.findLoginUser(7L)).thenReturn(Optional.of(NO_PROFILE));
        when(users.findLoginUser(9L)).thenReturn(Optional.empty());
        var resolver = resolver(Mode.REDIS, Duration.ofSeconds(60));
        // when
        resolver.resolve(7L); var noProfile = resolver.resolve(7L);
        resolver.resolve(9L); var missing = resolver.resolve(9L);
        // then
        assertThat(noProfile).contains(NO_PROFILE);
        assertThat(missing).isEmpty();
        assertThat(store.values).isEmpty();
        verify(users, times(2)).findLoginUser(7L);
        verify(users, times(2)).findLoginUser(9L);
    }

    @DisplayName("Redis 읽기가 실패하면 DB 결과로 응답하고 이번 요청에서는 쓰지 않는다")
    @Test
    void readFailureFallsBackWithoutWrite() {
        // given
        when(users.findLoginUser(7L)).thenReturn(Optional.of(OB));
        store.failing = true;
        var resolver = resolver(Mode.REDIS, Duration.ofSeconds(60));
        // when
        var result = resolver.resolve(7L);
        // then
        assertThat(result).contains(OB);
        assertThat(store.calls).isEqualTo(1);
        assertThat(count("redis", "redis_error")).isEqualTo(1);
    }

    @DisplayName("Redis 쓰기가 실패해도 응답은 정상이다")
    @Test
    void writeFailureIsIgnored() {
        // given
        when(users.findLoginUser(7L)).thenReturn(Optional.of(OB));
        store.failingWrites = true;
        // when
        var result = resolver(Mode.REDIS, Duration.ofSeconds(60)).resolve(7L);
        // then
        assertThat(result).contains(OB);
        assertThat(store.values).isEmpty();
    }

    @DisplayName("차단기가 열리면 Redis를 부르지 않고 DB로 확인한다")
    @Test
    void openCircuitSkipsRedis() {
        // given
        when(users.findLoginUser(7L)).thenReturn(Optional.of(OB));
        store.failing = true;
        var resolver = resolver(Mode.REDIS, Duration.ofSeconds(60));
        for (int i = 0; i < 5; i++) resolver.resolve(7L);
        int calls = store.calls;
        // when
        var result = resolver.resolve(7L);
        // then
        assertThat(result).contains(OB);
        assertThat(store.calls).isEqualTo(calls);
        assertThat(count("redis", "skipped")).isEqualTo(1);
    }

    @DisplayName("읽을 수 없는 값은 DB로 확인한 뒤 새 값으로 덮어쓴다")
    @Test
    void unreadableValueIsReplaced() {
        // given
        when(users.findLoginUser(7L)).thenReturn(Optional.of(OB));
        var resolver = resolver(Mode.REDIS, Duration.ofSeconds(60));
        for (String broken : new String[]{"not-json", "{\"memberId\":12,\"role\":\"이전 기수\"}", "{\"memberId\":null,\"role\":\"OB\"}"}) {
            store.values.put(KEY, broken);
            // when
            var result = resolver.resolve(7L);
            // then
            assertThat(result).contains(OB);
            assertThat(store.values.get(KEY)).isEqualTo("{\"memberId\":12,\"role\":\"OB\"}");
        }
        assertThat(count("redis", "decode_error")).isEqualTo(3);
    }

    @DisplayName("읽을 수 없는 값인데 계정·프로필이 없어 덮어쓸 수 없으면 지운다")
    @Test
    void unreadableValueWithoutReplacementIsDeleted() {
        // given
        when(users.findLoginUser(7L)).thenReturn(Optional.of(NO_PROFILE));
        store.values.put(KEY, "not-json");
        // when
        var result = resolver(Mode.REDIS, Duration.ofSeconds(60)).resolve(7L);
        // then
        assertThat(result).contains(NO_PROFILE);
        assertThat(store.values).doesNotContainKey(KEY);
    }

    @DisplayName("캐시에 없으면 miss와 db를 함께 센다")
    @Test
    void countsMiss() {
        // given
        when(users.findLoginUser(7L)).thenReturn(Optional.of(OB));
        // when
        resolver(Mode.REDIS, Duration.ofSeconds(60)).resolve(7L);
        // then
        assertThat(count("redis", "miss")).isEqualTo(1);
        assertThat(count("redis", "db")).isEqualTo(1);
    }

    @DisplayName("트랜잭션이 롤백되면 무효화하지 않는다")
    @Test
    void doesNotEvictOnRollback() {
        // given
        store.values.put(KEY, "{\"memberId\":12,\"role\":\"OB\"}");
        var resolver = resolver(Mode.REDIS, Duration.ofSeconds(60));
        TransactionSynchronizationManager.initSynchronization();
        // when
        resolver.evictAfterCommit(7L);
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        // then
        assertThat(store.values).containsKey(KEY);
    }

    @DisplayName("local: TTL 안에는 메모리에서, TTL이 지나면 DB에서 다시 읽는다")
    @Test
    void localRespectsTtl() {
        // given
        when(users.findLoginUser(7L)).thenReturn(Optional.of(OB), Optional.empty());
        var resolver = resolver(Mode.LOCAL, Duration.ofSeconds(60));
        resolver.resolve(7L);
        now.addAndGet(Duration.ofSeconds(59).toNanos());
        var withinTtl = resolver.resolve(7L);
        // when: 계정이 DB에서 지워지고 TTL이 지남
        now.addAndGet(Duration.ofSeconds(1).toNanos());
        var afterTtl = resolver.resolve(7L);
        // then
        assertThat(withinTtl).contains(OB);
        assertThat(afterTtl).isEmpty();
        verify(users, times(2)).findLoginUser(7L);
        assertThat(store.calls).isZero();
    }

    @DisplayName("db 모드와 TTL 0은 매번 DB로 확인한다")
    @Test
    void dbModeAndZeroTtlAlwaysReadDb() {
        // given
        when(users.findLoginUser(7L)).thenReturn(Optional.of(OB));
        var db = resolver(Mode.DB, Duration.ofSeconds(60));
        var zeroTtl = resolver(Mode.REDIS, Duration.ZERO);
        // when
        db.resolve(7L); db.resolve(7L); zeroTtl.resolve(7L);
        // then
        verify(users, times(3)).findLoginUser(7L);
        assertThat(store.calls).isZero();
    }

    @DisplayName("트랜잭션 안의 무효화는 커밋된 뒤에만 실행된다")
    @Test
    void evictsOnlyAfterCommit() {
        // given
        store.values.put(KEY, "{\"memberId\":12,\"role\":\"OB\"}");
        var resolver = resolver(Mode.REDIS, Duration.ofSeconds(60));
        TransactionSynchronizationManager.initSynchronization();
        // when
        resolver.evictAfterCommit(7L);
        boolean keptBeforeCommit = store.values.containsKey(KEY);
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        // then
        assertThat(keptBeforeCommit).isTrue();
        assertThat(store.values).doesNotContainKey(KEY);
    }

    @DisplayName("무효화가 실패해도 예외를 던지지 않는다")
    @Test
    void evictFailureIsIgnored() {
        // given
        store.failing = true;
        var resolver = resolver(Mode.REDIS, Duration.ofSeconds(60));
        // when
        resolver.evictAfterCommit(7L);
        // then
        assertThat(count("redis", "evict_error")).isEqualTo(1);
    }

    @DisplayName("음수 TTL과 알 수 없는 모드는 시작할 때 거절한다")
    @Test
    void rejectsInvalidSettings() {
        assertThatThrownBy(() -> resolver(Mode.LOCAL, Duration.ofSeconds(-1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginUserResolver(users, redis, new ObjectMapper(), registry, "memory", Duration.ofSeconds(60)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
