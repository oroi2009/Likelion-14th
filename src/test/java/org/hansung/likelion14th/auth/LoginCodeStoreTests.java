package org.hansung.likelion14th.auth;
import java.time.*;
import java.util.concurrent.*;
import org.hansung.likelion14th.global.oauth.LoginCodeStore;
import org.hansung.likelion14th.global.exception.BaseException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import static org.assertj.core.api.Assertions.*;

class LoginCodeStoreTests {
    private Instant now = Instant.parse("2026-11-17T00:00:00Z");
    private final LoginCodeStore codes = new LoginCodeStore(new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    });
    @DisplayName("로그인 코드는 세션 없이 한 번만 교환할 수 있다")
    @Test
    void singleUseWithoutSession() {
        // given
        String code = codes.issue(1L);

        // when
        Throwable wrongCode = catchThrowable(() -> codes.consume("wrong"));
        Long userId = codes.consume(code);
        Throwable reusedCode = catchThrowable(() -> codes.consume(code));

        // then
        assertThat(wrongCode).isInstanceOf(BaseException.class);
        assertThat(userId).isEqualTo(1L);
        assertThat(reusedCode).isInstanceOf(BaseException.class);
    }
    @DisplayName("로그인 코드는 5분 직전까지 교환할 수 있다")
    @Test
    void acceptsCodeBeforeFiveMinutes() {
        // given: 다른 코드 발급 시 만료 코드 정리가 유효한 코드를 지우지 않아야 한다.
        String code = codes.issue(1L);
        now = now.plusSeconds(299);
        codes.issue(2L);

        // when
        Long userId = codes.consume(code);

        // then
        assertThat(userId).isEqualTo(1L);
    }

    @DisplayName("로그인 코드는 발급 후 5분이 되면 만료된다")
    @Test
    void expiresAtFiveMinutes() {
        // given
        String code = codes.issue(1L);
        now = now.plusSeconds(300);

        // when
        Throwable error = catchThrowable(() -> codes.consume(code));

        // then
        assertThat(error).isInstanceOf(BaseException.class);
    }
    @DisplayName("같은 코드의 동시 교환은 한 요청만 성공한다")
    @Test
    void onlyOneConcurrentExchangeSucceeds() throws Exception {
        // given
        String code = codes.issue(1L);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Boolean> task = () -> {
                start.await();
                try {
                    codes.consume(code);
                    return true;
                } catch (BaseException e) {
                    return false;
                }
            };

            // when
            var a = pool.submit(task);
            var b = pool.submit(task);
            start.countDown();
            boolean first = a.get(5, TimeUnit.SECONDS);
            boolean second = b.get(5, TimeUnit.SECONDS);

            // then
            assertThat(first ^ second).isTrue();
        }
    }
}
