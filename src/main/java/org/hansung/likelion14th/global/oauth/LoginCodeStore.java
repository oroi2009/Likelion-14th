package org.hansung.likelion14th.global.oauth;
import jakarta.servlet.http.HttpSession;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.springframework.stereotype.Component;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;

/** 브라우저의 임시 로그인 세션에 바인딩된 5분 일회용 코드. 단일 서버 기준. */
@Component
public class LoginCodeStore {
    private static final int CODE_TTL_SECONDS = 300;
    private static final int SESSION_TIMEOUT_SECONDS = 600;
    private static final String KEY = LoginCodeStore.class.getName();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;
    public LoginCodeStore(Clock jwtClock) { this.clock = jwtClock; }
    public String issue(HttpSession session, Long userId) {
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        synchronized (session) {
            session.setMaxInactiveInterval(SESSION_TIMEOUT_SECONDS);
            session.setAttribute(KEY, new Entry(code, userId, clock.instant().plusSeconds(CODE_TTL_SECONDS)));
        }
        return code;
    }
    public Long consume(HttpSession session, String code) {
        if (session == null || code == null) throw invalid();
        synchronized (session) {
            try {
                Entry entry = (Entry) session.getAttribute(KEY);
                if (entry == null || !entry.expiresAt().isAfter(clock.instant())
                        || !MessageDigest.isEqual(entry.code().getBytes(StandardCharsets.UTF_8),
                        code.getBytes(StandardCharsets.UTF_8))) throw invalid();
                session.removeAttribute(KEY);
                session.invalidate();
                return entry.userId();
            } catch (IllegalStateException expiredSession) { throw invalid(); }
        }
    }
    private BaseException invalid() { return new BaseException(ErrorResponseCode.INVALID_LOGIN_CODE); }
    private record Entry(String code, Long userId, Instant expiresAt) implements Serializable {}
}
