package org.hansung.likelion14th.global.jwt;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.hansung.likelion14th.global.exception.GlobalExceptionHandler;
import org.hansung.likelion14th.global.jwt.exception.TokenExpiredException;
import org.hansung.likelion14th.global.jwt.exception.TokenInvalidException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class JwtTests {
    private static final Instant NOW = Instant.parse("2026-11-17T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private final SecretKey key = Keys.hmacShaKeyFor("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private final JwtTokenProvider provider = new JwtTokenProvider(key, CLOCK, "test", 1800000);
    private final JwtTokenUtil util = new JwtTokenUtil(new JwtConfig().jwtParser(key, CLOCK, "test"), CLOCK);

    @Test
    void issuedTokenContainsIdentityAndLifetime() {
        var claims = util.parseClaims(provider.createAccessToken(1L));
        assertThat(claims.getSubject()).isEqualTo("1");
        assertThat(claims.getIssuer()).isEqualTo("test");
        assertThat(claims.get("token_type")).isEqualTo("access");
        assertThat(claims.getIssuedAt().toInstant()).isEqualTo(NOW);
        assertThat(claims.getExpiration().toInstant()).isEqualTo(NOW.plusSeconds(1800));
        assertThat(util.getUserId(provider.createAccessToken(2L))).isEqualTo(2L);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "broken", "a.b.c"})
    void rejectsMalformedTokens(String token) {
        assertThatThrownBy(() -> util.parseClaims(token)).isInstanceOf(TokenInvalidException.class);
    }

    @Test
    void rejectsOtherSigningKeyAndUnsignedTokens() {
        SecretKey other = Jwts.SIG.HS256.key().build();
        assertThatThrownBy(() -> util.parseClaims(claims().signWith(other).compact()))
                .isInstanceOf(TokenInvalidException.class);
        assertThatThrownBy(() -> util.parseClaims(claims().compact()))
                .isInstanceOf(TokenInvalidException.class);
    }

    @Test
    void rejectsExpiredTokenIncludingExactBoundary() {
        String token = provider.createAccessToken(1L);
        for (long seconds : new long[]{1800, 1801}) {
            Clock later = Clock.fixed(NOW.plusSeconds(seconds), ZoneOffset.UTC);
            var laterUtil = new JwtTokenUtil(new JwtConfig().jwtParser(key, later, "test"), later);
            assertThatThrownBy(() -> laterUtil.parseClaims(token)).isInstanceOf(TokenExpiredException.class);
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"0", "-1", "abc", "01", "9223372036854775808"})
    void rejectsInvalidSubject(String subject) {
        assertInvalid(claims().subject(subject));
    }

    @Test
    void rejectsMissingOrWrongClaims() {
        assertInvalid(claims().issuer(null));
        assertInvalid(claims().issuer("other"));
        assertInvalid(claims().claim("token_type", null));
        assertInvalid(claims().claim("token_type", "refresh"));
        assertInvalid(claims().expiration(null));
        assertInvalid(claims().issuedAt(null));
        assertInvalid(claims().issuedAt(Date.from(NOW.plusSeconds(1))));
        assertInvalid(claims().issuedAt(Date.from(NOW.plusSeconds(120))));
    }

    @Test
    void missingHeaderIsNotAuthentication() {
        assertThat(util.resolveToken(new MockHttpServletRequest())).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bearer abc", "bearer abc", "BEARER  abc"})
    void acceptsBearerSchemeCaseInsensitively(String header) {
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", header);
        assertThat(util.resolveToken(request)).isEqualTo("abc");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "Basic abc", "Bearer", "Bearer ", "Bearer abc def", "Bearer abc,def", "Bearer abc ", "Bearer\tabc"})
    void rejectsMalformedAuthorization(String header) {
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", header);
        assertThatThrownBy(() -> util.resolveToken(request)).isInstanceOf(TokenInvalidException.class);
    }

    @Test
    void rejectsDuplicateAuthorizationHeaders() {
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer one");
        request.addHeader("Authorization", "Bearer two");
        assertThatThrownBy(() -> util.resolveToken(request)).isInstanceOf(TokenInvalidException.class);
    }

    @Test
    void rejectsInvalidIssuanceInputsAndConfiguration() {
        assertThatThrownBy(() -> provider.createAccessToken(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> provider.createAccessToken(0L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JwtTokenProvider(key, CLOCK, "test", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JwtTokenProvider(key, CLOCK, "", 1000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JwtConfig().jwtSecretKey("c2hvcnQ="))
                .isInstanceOf(io.jsonwebtoken.security.WeakKeyException.class);
    }

    @Test
    void tokenExceptionsUseCommonUnauthorizedEnvelope() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new ProbeController(util))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get("/__test/jwt").header("Authorization", "broken"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_401_3"))
                .andExpect(jsonPath("$.isSuccess").value(false));
        String expired = claims().issuedAt(Date.from(NOW.minusSeconds(120)))
                .expiration(Date.from(NOW.minusSeconds(60))).signWith(key).compact();
        mvc.perform(get("/__test/jwt").header("Authorization", expired))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_401_2"));
    }

    private JwtBuilder claims() {
        return Jwts.builder().subject("1").issuer("test").claim("token_type", "access")
                .issuedAt(Date.from(NOW)).expiration(Date.from(NOW.plusSeconds(60)));
    }

    private void assertInvalid(JwtBuilder builder) {
        String token = builder.signWith(key).compact();
        assertThatThrownBy(() -> util.parseClaims(token)).isInstanceOf(TokenInvalidException.class);
    }

    @RestController
    static class ProbeController {
        private final JwtTokenUtil util;
        ProbeController(JwtTokenUtil util) { this.util = util; }
        @GetMapping("/__test/jwt")
        Long read(@RequestHeader("Authorization") String token) { return util.getUserId(token); }
    }
}
