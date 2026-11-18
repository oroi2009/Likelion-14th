package org.hansung.likelion14th.global.jwt;

import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;

@Component
public class JwtTokenProvider {
    private final SecretKey key;
    private final Clock clock;
    private final String issuer;
    private final long accessExpiration;

    public JwtTokenProvider(SecretKey jwtSecretKey, Clock jwtClock,
                            @Value("${jwt.issuer}") String issuer,
                            @Value("${jwt.access.expiration}") long accessExpiration) {
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalArgumentException("JWT 발급자는 비어 있을 수 없습니다.");
        }
        if (accessExpiration < 1000) {
            throw new IllegalArgumentException("Access Token 유효 시간은 1000ms 이상이어야 합니다.");
        }
        this.key = jwtSecretKey;
        this.clock = jwtClock;
        this.issuer = issuer;
        this.accessExpiration = accessExpiration;
    }

    public String createAccessToken(Long userId) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("회원 ID는 양수여야 합니다.");
        }
        Instant now = clock.instant();
        return Jwts.builder()
                .subject(userId.toString())
                .issuer(issuer)
                .claim("token_type", "access")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(accessExpiration)))
                .signWith(key)
                .compact();
    }
}
