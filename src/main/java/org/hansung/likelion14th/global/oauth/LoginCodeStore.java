package org.hansung.likelion14th.global.oauth;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.domain.auth.exception.AuthErrorCode;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 서버 메모리에 보관하는 5분 일회용 코드. 교환 요청에 쿠키가 필요 없다. 단일 서버 기준. */
@Component
public class LoginCodeStore {
    private static final int CODE_TTL_SECONDS = 300;
    // 원문 코드 대신 SHA-256 값을 키로 보관한다.
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;
    public LoginCodeStore(Clock jwtClock) { this.clock = jwtClock; }
    public String issue(Long userId) {
        Instant now = clock.instant();
        entries.values().removeIf(entry -> !entry.expiresAt().isAfter(now));
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        entries.put(digest(code), new Entry(userId, now.plusSeconds(CODE_TTL_SECONDS)));
        return code;
    }
    public Long consume(String code) {
        if (code == null) throw invalid();
        // remove가 원자적이므로 같은 코드의 동시 교환은 한 요청만 성공한다.
        Entry entry = entries.remove(digest(code));
        if (entry == null || !entry.expiresAt().isAfter(clock.instant())) throw invalid();
        return entry.userId();
    }
    private static String digest(String code) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(code.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private BaseException invalid() { return new BaseException(AuthErrorCode.INVALID_LOGIN_CODE); }
    private record Entry(Long userId, Instant expiresAt) {}
}
