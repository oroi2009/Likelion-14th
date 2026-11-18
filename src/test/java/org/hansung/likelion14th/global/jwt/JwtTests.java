package org.hansung.likelion14th.global.jwt;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.hansung.likelion14th.global.jwt.exception.TokenExpiredException;
import org.hansung.likelion14th.global.jwt.exception.TokenInvalidException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;

import static org.assertj.core.api.Assertions.*;

class JwtTests {
    private static final Instant NOW = Instant.parse("2026-11-17T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private final SecretKey key = Keys.hmacShaKeyFor("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private final JwtTokenProvider provider = new JwtTokenProvider(key, CLOCK, "test", 1800000);
    private final JwtTokenUtil util = new JwtTokenUtil(new JwtConfig().jwtParser(key, CLOCK, "test"), CLOCK);

    @DisplayName("발급 토큰에서 회원 ID와 발급자·종류·유효 시간을 확인한다")
    @Test
    void issuedTokenContainsIdentityAndLifetime() {
        // given
        Long userId = 1L;

        // when
        String token = provider.createAccessToken(userId);
        var claims = util.parseClaims(token);
        Long parsedUserId = util.getUserId(token);

        // then
        assertThat(parsedUserId).isEqualTo(userId);
        assertThat(claims.getSubject()).isEqualTo("1");
        assertThat(claims.getIssuer()).isEqualTo("test");
        assertThat(claims.get("token_type")).isEqualTo("access");
        assertThat(claims.getIssuedAt().toInstant()).isEqualTo(NOW);
        assertThat(claims.getExpiration().toInstant()).isEqualTo(NOW.plusSeconds(1800));
    }

    @DisplayName("비어 있거나 형식이 깨진 JWT를 거절한다")
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "broken", "a.b.c"})
    void rejectsMalformedTokens(String token) {
        // given: 파라미터로 전달된 비정상 토큰

        // when
        Throwable error = catchThrowable(() -> util.parseClaims(token));

        // then
        assertThat(error).isInstanceOf(TokenInvalidException.class);
    }

    @DisplayName("다른 키로 서명하거나 서명하지 않은 JWT를 거절한다")
    @Test
    void rejectsOtherSigningKeyAndUnsignedTokens() {
        // given
        SecretKey other = Jwts.SIG.HS256.key().build();
        String otherKeyToken = claims().signWith(other).compact();
        String unsignedToken = claims().compact();

        // when
        Throwable signatureError = catchThrowable(() -> util.parseClaims(otherKeyToken));
        Throwable unsignedError = catchThrowable(() -> util.parseClaims(unsignedToken));

        // then
        assertThat(signatureError).isInstanceOf(TokenInvalidException.class);
        assertThat(unsignedError).isInstanceOf(TokenInvalidException.class);
    }

    @DisplayName("만료 시각에 도달한 JWT와 이미 만료된 JWT를 거절한다")
    @Test
    void rejectsExpiredTokenIncludingExactBoundary() {
        // given
        String token = provider.createAccessToken(1L);
        for (long seconds : new long[]{1800, 1801}) {
            Clock later = Clock.fixed(NOW.plusSeconds(seconds), ZoneOffset.UTC);
            var laterUtil = new JwtTokenUtil(new JwtConfig().jwtParser(key, later, "test"), later);

            // when
            Throwable error = catchThrowable(() -> laterUtil.parseClaims(token));

            // then
            assertThat(error).isInstanceOf(TokenExpiredException.class);
        }
    }

    @DisplayName("회원 ID가 누락되거나 양수 Long 형식이 아니면 거절한다")
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"0", "-1", "abc", "01", "9223372036854775808"})
    void rejectsInvalidSubject(String subject) {
        // given
        String token = claims().subject(subject).signWith(key).compact();

        // when
        Throwable error = catchThrowable(() -> util.parseClaims(token));

        // then
        assertThat(error).isInstanceOf(TokenInvalidException.class);
    }

    @DisplayName("필수 claim 누락과 잘못된 발급자·토큰 종류·발급 시각을 거절한다")
    @Test
    void rejectsMissingOrWrongClaims() {
        // given
        var invalidTokens = java.util.List.of(
                claims().issuer(null).signWith(key).compact(),
                claims().issuer("other").signWith(key).compact(),
                claims().claim("token_type", null).signWith(key).compact(),
                claims().claim("token_type", "refresh").signWith(key).compact(),
                claims().expiration(null).signWith(key).compact(),
                claims().issuedAt(null).signWith(key).compact(),
                claims().issuedAt(Date.from(NOW.plusSeconds(1))).signWith(key).compact()
        );
        for (String token : invalidTokens) {
            // when
            Throwable error = catchThrowable(() -> util.parseClaims(token));

            // then
            assertThat(error).isInstanceOf(TokenInvalidException.class);
        }
    }

    @DisplayName("인증 헤더가 없으면 토큰이 없는 것으로 처리한다")
    @Test
    void missingHeaderIsNotAuthentication() {
        // given
        var request = new MockHttpServletRequest();

        // when
        String token = util.resolveToken(request);

        // then
        assertThat(token).isNull();
    }

    @DisplayName("Bearer 인증 방식의 대소문자를 구분하지 않고 토큰을 추출한다")
    @ParameterizedTest
    @ValueSource(strings = {"Bearer abc", "bearer abc", "BEARER  abc"})
    void acceptsBearerSchemeCaseInsensitively(String header) {
        // given
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", header);

        // when
        String token = util.resolveToken(request);

        // then
        assertThat(token).isEqualTo("abc");
    }

    @DisplayName("잘못된 인증 방식과 토큰 구분 형식을 거절한다")
    @ParameterizedTest
    @ValueSource(strings = {"", " ", "Basic abc", "Bearer", "Bearer ", "Bearer abc def", "Bearer abc,def", "Bearer abc ", "Bearer\tabc"})
    void rejectsMalformedAuthorization(String header) {
        // given
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", header);

        // when
        Throwable error = catchThrowable(() -> util.resolveToken(request));

        // then
        assertThat(error).isInstanceOf(TokenInvalidException.class);
    }

    @DisplayName("Authorization 헤더가 중복되면 거절한다")
    @Test
    void rejectsDuplicateAuthorizationHeaders() {
        // given
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer one");
        request.addHeader("Authorization", "Bearer two");

        // when
        Throwable error = catchThrowable(() -> util.resolveToken(request));

        // then
        assertThat(error).isInstanceOf(TokenInvalidException.class);
    }

    @DisplayName("잘못된 발급 입력과 짧은 서명 키 설정을 거절한다")
    @Test
    void rejectsInvalidIssuanceInputsAndConfiguration() {
        // given
        String shortSecret = "c2hvcnQ=";

        // when
        Throwable nullId = catchThrowable(() -> provider.createAccessToken(null));
        Throwable zeroId = catchThrowable(() -> provider.createAccessToken(0L));
        Throwable invalidLifetime = catchThrowable(() -> new JwtTokenProvider(key, CLOCK, "test", 0));
        Throwable missingIssuer = catchThrowable(() -> new JwtTokenProvider(key, CLOCK, "", 1000));
        Throwable weakKey = catchThrowable(() -> new JwtConfig().jwtSecretKey(shortSecret));

        // then
        assertThat(nullId).isInstanceOf(IllegalArgumentException.class);
        assertThat(zeroId).isInstanceOf(IllegalArgumentException.class);
        assertThat(invalidLifetime).isInstanceOf(IllegalArgumentException.class);
        assertThat(missingIssuer).isInstanceOf(IllegalArgumentException.class);
        assertThat(weakKey).isInstanceOf(io.jsonwebtoken.security.WeakKeyException.class);
    }

    private JwtBuilder claims() {
        return Jwts.builder().subject("1").issuer("test").claim("token_type", "access")
                .issuedAt(Date.from(NOW)).expiration(Date.from(NOW.plusSeconds(60)));
    }

}
