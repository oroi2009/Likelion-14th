package org.hansung.likelion14th.global.jwt;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserExistenceCacheTests {
    private final UserRepository users = mock(UserRepository.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final AtomicLong now = new AtomicLong(1_000);

    private UserExistenceCache cache(Duration ttl) {
        return new UserExistenceCache(users, registry, ttl, now::get);
    }

    private double count(String result) {
        return registry.get("auth.user.check").tag("result", result).counter().count();
    }

    @Test
    void remembersExistingUserWithinTtlWithoutDb() {
        // given
        when(users.existsById(7L)).thenReturn(true);
        var cache = cache(Duration.ofSeconds(60));

        // when
        boolean first = cache.exists(7L);
        now.addAndGet(Duration.ofSeconds(59).toNanos());
        boolean second = cache.exists(7L);

        // then
        assertThat(first).isTrue();
        assertThat(second).isTrue();
        verify(users, times(1)).existsById(7L);
        assertThat(count("db")).isEqualTo(1);
        assertThat(count("cache_hit")).isEqualTo(1);
    }

    @Test
    void checksDbAgainAfterTtlAndRejectsDeletedUser() {
        // given
        when(users.existsById(7L)).thenReturn(true, false);
        var cache = cache(Duration.ofSeconds(60));
        cache.exists(7L);

        // when: 계정이 DB에서 삭제되고 TTL이 지남
        now.addAndGet(Duration.ofSeconds(60).toNanos());
        boolean afterTtl = cache.exists(7L);

        // then
        assertThat(afterTtl).isFalse();
        verify(users, times(2)).existsById(7L);
    }

    @Test
    void neverRemembersMissingUser() {
        // given
        when(users.existsById(9L)).thenReturn(false);
        var cache = cache(Duration.ofSeconds(60));

        // when
        boolean first = cache.exists(9L);
        boolean second = cache.exists(9L);

        // then
        assertThat(first).isFalse();
        assertThat(second).isFalse();
        verify(users, times(2)).existsById(9L);
    }

    @Test
    void zeroTtlChecksDbEveryTime() {
        // given
        when(users.existsById(7L)).thenReturn(true);
        var cache = cache(Duration.ZERO);

        // when
        cache.exists(7L);
        cache.exists(7L);

        // then
        verify(users, times(2)).existsById(7L);
        assertThat(count("cache_hit")).isZero();
    }

    @Test
    void rejectsNegativeTtl() {
        assertThatThrownBy(() -> cache(Duration.ofSeconds(-1))).isInstanceOf(IllegalArgumentException.class);
    }
}
