package org.hansung.likelion14th.auth;
import java.time.*;
import java.util.concurrent.*;
import org.hansung.likelion14th.global.oauth.LoginCodeStore;
import org.hansung.likelion14th.global.exception.BaseException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.springframework.mock.web.MockHttpSession;
import static org.assertj.core.api.Assertions.*;

class LoginCodeStoreTests {
    private final Instant now = Instant.parse("2026-11-17T00:00:00Z");
    private final LoginCodeStore codes = new LoginCodeStore(Clock.fixed(now, ZoneOffset.UTC));
    @DisplayName("로그인 코드는 발급받은 세션에서 한 번만 교환할 수 있다")
    @Test
    void boundToSessionAndSingleUse() {
        // given
        var session = new MockHttpSession();
        String code = codes.issue(session, 1L);

        // when
        Throwable wrongSession = catchThrowable(() -> codes.consume(new MockHttpSession(), code));
        Throwable wrongCode = catchThrowable(() -> codes.consume(session, "wrong"));
        Long userId = codes.consume(session, code);
        Throwable reusedCode = catchThrowable(() -> codes.consume(session, code));

        // then
        assertThat(wrongSession).isInstanceOf(BaseException.class);
        assertThat(wrongCode).isInstanceOf(BaseException.class);
        assertThat(userId).isEqualTo(1L);
        assertThat(reusedCode).isInstanceOf(BaseException.class);
    }
    @DisplayName("로그인 코드는 5분 직전까지 교환할 수 있고 세션이 먼저 만료되지 않는다")
    @Test
    void acceptsCodeBeforeFiveMinutes() {
        // given
        var session = new MockHttpSession();
        String code = codes.issue(session, 1L);
        int sessionTimeout = session.getMaxInactiveInterval();
        var later = new LoginCodeStore(Clock.fixed(now.plusSeconds(299), ZoneOffset.UTC));

        // when
        Long userId = later.consume(session, code);

        // then
        assertThat(userId).isEqualTo(1L);
        assertThat(sessionTimeout).isGreaterThan(300);
    }

    @DisplayName("로그인 코드는 발급 후 5분이 되면 만료된다")
    @Test
    void expiresAtFiveMinutes() {
        // given
        var session = new MockHttpSession();
        String code = codes.issue(session, 1L);
        var later = new LoginCodeStore(Clock.fixed(now.plusSeconds(300), ZoneOffset.UTC));

        // when
        Throwable error = catchThrowable(() -> later.consume(session, code));

        // then
        assertThat(error).isInstanceOf(BaseException.class);
    }
    @DisplayName("같은 코드의 동시 교환은 한 요청만 성공한다")
    @Test
    void onlyOneConcurrentExchangeSucceeds() throws Exception {
        // given
        var session = new MockHttpSession();
        String code = codes.issue(session, 1L);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Boolean> task = () -> {
                start.await();
                try {
                    codes.consume(session, code);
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
