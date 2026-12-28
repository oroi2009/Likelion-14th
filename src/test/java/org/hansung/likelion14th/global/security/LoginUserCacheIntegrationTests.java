package org.hansung.likelion14th.global.security;

import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 캐시를 켠 상태의 인증 흐름(ADR-0012). 캐시 자체의 세부 동작은 LoginUserResolverTests에서 본다. */
class LoginUserCacheIntegrationTests {
    private static final String OB_PROFILE = "{\"displayName\":\"선배\",\"role\":\"OB\"}";

    abstract static class Base {
        @Autowired MockMvc mvc;
        @Autowired UserRepository users;
        @Autowired MemberRepository members;
        @Autowired JwtTokenProvider tokens;
        String token;

        @BeforeEach
        void prepare() {
            members.deleteAll();
            users.deleteAll();
            token = tokens.createAccessToken(users.saveAndFlush(User.create("cache-reader")).getId());
        }

        void registersObAndReadsProjectsImmediately() throws Exception {
            // given: 프로필 등록 전에는 OB 전용 API가 403
            mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
            // when
            var created = mvc.perform(post("/api/members/me").header("Authorization", "Bearer " + token)
                    .contentType("application/json").content(OB_PROFILE));
            var projects = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token));
            // then: 캐시 TTL을 기다리지 않고 바로 OB로 통과한다
            created.andExpect(status().isCreated());
            projects.andExpect(status().isOk());
        }
    }

    @Nested
    @SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:login-cache-local;DB_CLOSE_DELAY=-1",
        "app.cache.auth.mode=local", "app.auth.user-check-cache-ttl=60s"})
    @AutoConfigureMockMvc
    @ActiveProfiles("test")
    class Local extends Base {
        @DisplayName("local: 프로필 등록 직후 바로 OB 권한이 반영된다")
        @Test
        void profileRegistrationAppliesImmediately() throws Exception {
            registersObAndReadsProjectsImmediately();
        }

        @DisplayName("local: OB가 아닌 역할은 캐시에 올라간 뒤에도 OB 전용 API가 403이다")
        @Test
        void cachedNonObStaysForbidden() throws Exception {
            // given
            mvc.perform(post("/api/members/me").header("Authorization", "Bearer " + token).contentType("application/json")
                    .content("{\"displayName\":\"후배\",\"role\":\"MEMBER\",\"part\":\"BACKEND\"}")).andExpect(status().isCreated());
            // when: 첫 요청이 캐시를 채우고 두 번째는 캐시에서 읽는다
            var first = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token));
            var cached = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token));
            // then
            first.andExpect(status().isForbidden());
            cached.andExpect(status().isForbidden());
        }

        @DisplayName("local: 캐시된 계정이 지워져도 TTL 동안은 인증된다(ADR-0012가 받아들인 지연)")
        @Test
        void deletedUserStaysWithinTtl() throws Exception {
            // given
            mvc.perform(post("/api/members/me").header("Authorization", "Bearer " + token)
                    .contentType("application/json").content(OB_PROFILE)).andExpect(status().isCreated());
            mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
            // when
            members.deleteAll(); users.deleteAll();
            var result = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token));
            // then
            result.andExpect(status().isOk());
        }
    }

    @Nested
    @SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:login-cache-redis-down;DB_CLOSE_DELAY=-1",
        "app.cache.auth.mode=redis", "app.auth.user-check-cache-ttl=60s",
        // 아무것도 듣지 않는 포트: Redis 장애
        "spring.data.redis.port=1"})
    @AutoConfigureMockMvc
    @ActiveProfiles("test")
    class RedisDown extends Base {
        @DisplayName("redis 장애: DB로 확인해 가입·조회가 모두 성공하고 권한은 그대로 지켜진다")
        @Test
        void fallsBackToDb() throws Exception {
            registersObAndReadsProjectsImmediately();
        }

        @DisplayName("redis 장애: 없는 계정의 토큰은 그대로 401이다")
        @Test
        void missingUserStillRejected() throws Exception {
            // given
            users.deleteAll();
            // when
            var result = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token));
            // then
            result.andExpect(status().isUnauthorized());
        }
    }
}
