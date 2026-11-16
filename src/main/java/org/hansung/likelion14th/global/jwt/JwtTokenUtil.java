package org.hansung.likelion14th.global.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.global.jwt.exception.TokenExpiredException;
import org.hansung.likelion14th.global.jwt.exception.TokenInvalidException;
import org.springframework.stereotype.Component;

import java.time.Clock;

@Component
@RequiredArgsConstructor
public class JwtTokenUtil {
    private final JwtParser parser;
    private final Clock jwtClock;

    public Claims parseClaims(String token) {
        try {
            Claims claims = parser.parseSignedClaims(token).getPayload();
            // 서명만 유효하고 사용자/유효 기간이 빠진 토큰도 거절한다.
            String subject = claims.getSubject();
            if (subject == null || !subject.matches("[1-9][0-9]*")
                    || Long.parseLong(subject) <= 0
                    || claims.getIssuedAt() == null || claims.getExpiration() == null
                    || !claims.getExpiration().after(claims.getIssuedAt())
                    || claims.getIssuedAt().toInstant().isAfter(jwtClock.instant())) {
                throw new TokenInvalidException();
            }
            // JWT NumericDate의 만료 시각과 같은 순간에도 이미 만료된 것이다.
            if (!claims.getExpiration().toInstant().isAfter(jwtClock.instant())) {
                throw new TokenExpiredException();
            }
            return claims;
        } catch (ExpiredJwtException e) {
            throw new TokenExpiredException();
        } catch (JwtException | IllegalArgumentException e) {
            throw new TokenInvalidException();
        }
    }

    public Long getUserId(String token) {
        return Long.valueOf(parseClaims(token).getSubject());
    }

    public void validateTokenThrows(String token) {
        parseClaims(token);
    }

    /** 헤더 미제공만 null. 잘못 제공한 인증 정보는 유효하지 않은 토큰으로 처리한다. */
    public String resolveToken(HttpServletRequest request) {
        var headers = request.getHeaders("Authorization");
        if (headers == null || !headers.hasMoreElements()) {
            return null;
        }
        String header = headers.nextElement();
        if (headers.hasMoreElements() || header == null
                || !header.matches("(?i:Bearer) +[^\\s,]+")) {
            throw new TokenInvalidException();
        }
        return header.substring(header.indexOf(' ') + 1).stripLeading();
    }
}
