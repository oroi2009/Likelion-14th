package org.hansung.likelion14th.global.jwt;

import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.util.Date;

@Configuration
public class JwtConfig {
    @Bean
    public SecretKey jwtSecretKey(@Value("${jwt.secret}") String secret) {
        // Base64로 인코딩된 무작위 키. 운영 키의 기본값은 제공하지 않는다.
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
    }

    @Bean
    public Clock jwtClock() {
        return Clock.systemUTC();
    }

    @Bean
    public JwtParser jwtParser(SecretKey jwtSecretKey, Clock jwtClock,
                               @Value("${jwt.issuer}") String issuer) {
        return Jwts.parser()
                .verifyWith(jwtSecretKey)
                .requireIssuer(issuer)
                .require("token_type", "access")
                .clock(() -> Date.from(jwtClock.instant()))
                .build();
    }
}
