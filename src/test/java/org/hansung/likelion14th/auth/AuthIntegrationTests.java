package org.hansung.likelion14th.auth;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.SecretKey;
import org.hansung.likelion14th.domain.event.entity.Event;
import org.hansung.likelion14th.domain.event.repository.EventRepository;
import org.hansung.likelion14th.domain.member.entity.*;
import org.hansung.likelion14th.domain.member.repository.EventMemberRepository;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.domain.user.service.KakaoAccountService;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.hansung.likelion14th.global.jwt.JwtTokenUtil;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AuthIntegrationTests.ProbeController.class)
class AuthIntegrationTests {
    private static final HttpServer KAKAO = startProvider();
    private static final AtomicInteger tokenRequests = new AtomicInteger();
    private static volatile boolean failUserInfo;
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired EventRepository events;
    @Autowired EventMemberRepository members;
    @Autowired KakaoAccountService accounts;
    @Autowired JwtTokenProvider tokens;
    @Autowired JwtTokenUtil tokenUtil;
    @Autowired SecretKey key;
    private Event event;

    @DynamicPropertySource
    static void endpoints(DynamicPropertyRegistry registry) {
        String base = "http://localhost:" + KAKAO.getAddress().getPort();
        registry.add("spring.security.oauth2.client.provider.kakao.token-uri", () -> base + "/token");
        registry.add("spring.security.oauth2.client.provider.kakao.user-info-uri", () -> base + "/user");
    }
    @BeforeEach
    void prepare() {
        members.deleteAll(); events.deleteAll(); users.deleteAll(); failUserInfo = false;
        LocalDateTime now = LocalDateTime.of(2026, 12, 18, 18, 0);
        event = events.saveAndFlush(Event.create("멋사의 밤", now, null, 0, null,
                now.minusDays(1), now.plusDays(1), now.minusDays(1), now.plusDays(1),
                now.minusDays(1), now.plusDays(1), now.minusDays(1), now.plusDays(1)));
    }
    @AfterAll static void stopProvider() { KAKAO.stop(0); }

    @DisplayName("카카오 로그인 후 JWT로 API에 접근하며 임시 세션만으로는 접근할 수 없다")
    @Test
    void fullKakaoFlowIssuesJwtAndDoesNotAuthenticateBySession() throws Exception {
        // given: prepare()에서 행사와 모의 카카오 서버를 준비한다.

        // when
        MvcResult callback = login();
        String location = callback.getResponse().getRedirectedUrl();

        // then
        assertThat(location).startsWith("http://localhost:5173/auth/callback?code=").doesNotContain("accessToken", "eyJ");
        MockHttpSession session = (MockHttpSession) callback.getRequest().getSession(false);
        // when
        var sessionOnlyResponse = mvc.perform(get(profilePath()).session(session));

        // then
        sessionOnlyResponse.andExpect(status().isUnauthorized());
        String code = query(location, "code");

        // when
        var exchangeResponse = exchange(session, code);

        // then
        MvcResult exchange = exchangeResponse.andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.profileCompleted").value(false))
                .andExpect(jsonPath("$.data.role").isEmpty()).andReturn();
        String token = new ObjectMapper().readTree(exchange.getResponse().getContentAsString()).path("data").path("accessToken").asText();
        assertThat(tokenUtil.getUserId(token)).isEqualTo(users.findByKakaoSubject("123456").orElseThrow().getId());
        // when
        var authenticatedResponse = mvc.perform(get(profilePath()).header("Authorization", "Bearer " + token));

        // then
        authenticatedResponse.andExpect(status().isOk()).andExpect(jsonPath("$.data.profileCompleted").value(false));
        // when
        var otherSessionResponse = exchange(new MockHttpSession(), code);

        // then
        otherSessionResponse.andExpect(status().isUnauthorized());
        assertThat(session.isInvalid()).isTrue();
        // when
        login();

        // then
        assertThat(users.count()).isEqualTo(1);
    }

    @DisplayName("기존 행사 프로필의 OB·14기 역할을 영문 코드로 반환한다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = {"OB", "MEMBER"})
    void returnsEnglishRoleForFrontendRouting(MemberRole role) throws Exception {
        // given: prepare()에서 행사와 모의 카카오 서버를 준비한다.
        User user = users.findById(accounts.findOrCreate("123456")).orElseThrow();
        members.saveAndFlush(EventMember.create(event, user, "테스트", role == MemberRole.OB ? 13 : 14,
                role, role == MemberRole.OB ? null : Part.BACKEND));

        // when
        MvcResult callback = login();
        var loginResponse = exchange((MockHttpSession) callback.getRequest().getSession(false), query(callback.getResponse().getRedirectedUrl(), "code"));

        // then
        loginResponse.andExpect(status().isOk()).andExpect(jsonPath("$.data.profileCompleted").value(true))
                .andExpect(jsonPath("$.data.role").value(role.name()));
    }

    @DisplayName("로그인 세션이 없거나 state가 다르면 카카오 토큰 요청 전에 차단한다")
    @Test
    void rejectsMissingAndMismatchedStateWithoutCallingTokenEndpoint() throws Exception {
        // given: prepare()에서 행사와 모의 카카오 서버를 준비한다.
        int before = tokenRequests.get();
        // when
        var missingSessionResponse = mvc.perform(get("/login/oauth2/code/kakao").param("code", "test").param("state", "missing"));

        // then
        missingSessionResponse.andExpect(redirectedUrl("http://localhost:5173/auth/callback?error=KAKAO_LOGIN_FAILED"));
        // given: 새 로그인 요청에서 생성한 세션
        MvcResult start = mvc.perform(get("/oauth2/authorization/kakao")).andReturn();

        // when
        var mismatchedStateResponse = mvc.perform(get("/login/oauth2/code/kakao").session((MockHttpSession) start.getRequest().getSession(false))
                .param("code", "test").param("state", "wrong"));

        // then
        mismatchedStateResponse.andExpect(redirectedUrl("http://localhost:5173/auth/callback?error=KAKAO_LOGIN_FAILED"));
        assertThat(tokenRequests.get()).isEqualTo(before);
    }

    @DisplayName("카카오 사용자 조회 실패 시 계정을 생성하지 않고 실패 화면으로 이동한다")
    @Test
    void providerFailureRedirectsWithoutCreatingAccount() throws Exception {
        // given: prepare()에서 행사와 모의 카카오 서버를 준비한다.
        failUserInfo = true;

        // when
        MvcResult result = login();

        // then
        assertThat(result.getResponse().getRedirectedUrl()).endsWith("?error=KAKAO_LOGIN_FAILED");
        assertThat(users.count()).isZero();
    }

    @DisplayName("인증 실패는 공통 401로, 권한 부족은 공통 403으로 응답한다")
    @Test
    void jwtFilterHandlesMissingMalformedExpiredAndDeletedAccounts() throws Exception {
        // given: prepare()에서 행사와 모의 카카오 서버를 준비한다.
        // when
        var missingTokenResponse = mvc.perform(get(profilePath()));

        // then
        missingTokenResponse.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("GLOBAL_401_1"));
        // when
        var invalidTokenResponse = mvc.perform(get(profilePath()).header("Authorization", "Bearer broken"));

        // then
        invalidTokenResponse.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_401_3"));
        User user = users.saveAndFlush(User.create("98765"));
        String token = tokens.createAccessToken(user.getId());
        String expired = new JwtTokenProvider(key, Clock.fixed(Instant.parse("2000-01-01T00:00:00Z"), ZoneOffset.UTC),
                "likelion14th-test", 1000).createAccessToken(user.getId());
        // when
        var expiredTokenResponse = mvc.perform(get(profilePath()).header("Authorization", "Bearer " + expired));

        // then
        expiredTokenResponse.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("GLOBAL_401_2"));
        // when
        var forbiddenResponse = mvc.perform(get("/__test/admin").header("Authorization", "Bearer " + token));

        // then
        forbiddenResponse.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_403"));
        users.delete(user);
        // when
        var deletedUserResponse = mvc.perform(get(profilePath()).header("Authorization", "Bearer " + token));

        // then
        deletedUserResponse.andExpect(status().isUnauthorized());
    }

    @DisplayName("잘못된 코드 교환 입력과 허용되지 않은 Origin을 거절한다")
    @Test
    void validatesExchangeBodyAndCors() throws Exception {
        // given: prepare()에서 행사와 모의 카카오 서버를 준비한다.
        // when
        var invalidBodyResponse = mvc.perform(post("/api/auth/exchange").contentType("application/json").content("{}"));

        // then
        invalidBodyResponse.andExpect(status().isBadRequest());
        // when
        var allowedOriginResponse = mvc.perform(options("/api/auth/exchange").header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "content-type"));

        // then
        allowedOriginResponse.andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        // when
        var rejectedOriginResponse = mvc.perform(options("/api/auth/exchange").header("Origin", "https://untrusted.example")
                .header("Access-Control-Request-Method", "POST"));

        // then
        rejectedOriginResponse.andExpect(status().isForbidden());
    }

    @DisplayName("유효하지 않은 행사 ID는 400으로, 존재하지 않는 행사는 404로 응답한다")
    @Test
    void rejectsInvalidEventWithoutLeakingOtherProfiles() throws Exception {
        // given: prepare()에서 행사와 모의 카카오 서버를 준비한다.
        User user = users.saveAndFlush(User.create("54321"));
        String token = tokens.createAccessToken(user.getId());
        // when
        var invalidEventResponse = mvc.perform(get("/api/events/0/members/me").header("Authorization", "Bearer " + token));

        // then
        invalidEventResponse.andExpect(status().isBadRequest());
        // when
        var missingEventResponse = mvc.perform(get("/api/events/9223372036854775807/members/me").header("Authorization", "Bearer " + token));

        // then
        missingEventResponse.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EVENT_404_1"));
    }

    @DisplayName("동시 최초 로그인에서도 계정은 하나만 생성되고 같은 ID를 반환한다")
    @Test
    void concurrentFirstLoginsResolveSameUser() throws Exception {
        // given: prepare()에서 행사와 모의 카카오 서버를 준비한다.
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Long> task = () -> { start.await(); return accounts.findOrCreate("888888"); };

            // when
            Future<Long> a = pool.submit(task);
            Future<Long> b = pool.submit(task);
            start.countDown();
            Long firstId = a.get(10, TimeUnit.SECONDS);
            Long secondId = b.get(10, TimeUnit.SECONDS);

            // then
            assertThat(firstId).isEqualTo(secondId);
            assertThat(users.count()).isEqualTo(1);
        }
    }

    private String profilePath() { return "/api/events/" + event.getId() + "/members/me"; }
    private MvcResult login() throws Exception {
        MvcResult start = mvc.perform(get("/oauth2/authorization/kakao")).andExpect(status().is3xxRedirection()).andReturn();
        String state = query(start.getResponse().getRedirectedUrl(), "state");
        assertThat(state).isNotBlank();
        return mvc.perform(get("/login/oauth2/code/kakao").session((MockHttpSession) start.getRequest().getSession(false))
                .param("code", "provider-code").param("state", state)).andExpect(status().is3xxRedirection()).andReturn();
    }
    private org.springframework.test.web.servlet.ResultActions exchange(MockHttpSession session, String code) throws Exception {
        return mvc.perform(post("/api/auth/exchange").session(session).contentType("application/json")
                .content("{\"code\":\"" + code + "\",\"eventId\":" + event.getId() + "}"));
    }
    private static String query(String uri, String key) {
        return org.springframework.web.util.UriUtils.decode(
                UriComponentsBuilder.fromUriString(uri).build().getQueryParams().getFirst(key), StandardCharsets.UTF_8);
    }
    private static HttpServer startProvider() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/token", exchange -> {
                tokenRequests.incrementAndGet();
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                boolean valid = body.contains("code=provider-code") && body.contains("grant_type=authorization_code")
                        && body.contains("client_id=test-client") && body.contains("client_secret=test-secret");
                byte[] json = (valid ? "{\"access_token\":\"provider-token\",\"token_type\":\"bearer\",\"expires_in\":3600}"
                        : "{\"error\":\"invalid_grant\"}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(valid ? 200 : 400, json.length); exchange.getResponseBody().write(json); exchange.close();
            });
            server.createContext("/user", exchange -> {
                boolean valid = !failUserInfo && "Bearer provider-token".equals(exchange.getRequestHeaders().getFirst("Authorization"));
                byte[] json = (valid ? "{\"id\":123456}" : "{\"error\":\"invalid_token\"}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(valid ? 200 : 401, json.length); exchange.getResponseBody().write(json); exchange.close();
            });
            server.start(); return server;
        } catch (IOException e) { throw new IllegalStateException(e); }
    }
    @RestController
    static class ProbeController {
        @PreAuthorize("hasRole('ADMIN')") @GetMapping("/__test/admin")
        String admin() { return "ok"; }
    }
}
