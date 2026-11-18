package org.hansung.likelion14th.member;

import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.entity.Part;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:member-profile;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MemberIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired MemberRepository members;
    @Autowired JwtTokenProvider tokens;
    private User user;
    private String token;

    @BeforeEach
    void prepare() {
        members.deleteAll();
        users.deleteAll();
        user = users.saveAndFlush(User.create("123456"));
        token = tokens.createAccessToken(user.getId());
    }

    @DisplayName("모든 역할로 프로필을 만들 수 있고 생성 후 조회에 반영된다")
    @ParameterizedTest
    @EnumSource(MemberRole.class)
    void createsProfileForEveryRole(MemberRole role) throws Exception {
        // given
        boolean ob = role == MemberRole.OB;
        String body = "{\"displayName\":\"  동료  \",\"role\":\"" + role.name() + "\""
                + (ob ? "}" : ",\"part\":\"BACKEND\"}");

        // when
        var response = mvc.perform(post(path()).header("Authorization", "Bearer " + token)
                .contentType("application/json").content(body));
        var member = members.findByUserId(user.getId()).orElseThrow();
        var profile = mvc.perform(get(path()).header("Authorization", "Bearer " + token));

        // then
        response.andExpect(status().isCreated()).andExpect(jsonPath("$.httpStatus").value(201))
                .andExpect(jsonPath("$.data.profileCompleted").value(true))
                .andExpect(jsonPath("$.data.role").value(role.name()));
        assertThat(member.getDisplayName()).isEqualTo("동료");
        assertThat(member.getCohort()).isEqualTo(ob ? null : 14);
        assertThat(member.getPart()).isEqualTo(ob ? null : Part.BACKEND);
        profile.andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value(role.name()));
    }

    @DisplayName("동일 계정의 재제출은 409이며 최초 프로필을 덮어쓰지 않는다")
    @Test
    void duplicateDoesNotOverwriteProfile() throws Exception {
        // given
        mvc.perform(post(path()).header("Authorization", "Bearer " + token)
                .contentType("application/json").content(memberBody())).andExpect(status().isCreated());

        // when
        var response = mvc.perform(post(path()).header("Authorization", "Bearer " + token)
                .contentType("application/json").content("{\"displayName\":\"변경\",\"role\":\"OB\"}"));

        // then
        response.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEMBER_409_1"));
        var member = members.findByUserId(user.getId()).orElseThrow();
        assertThat(member.getDisplayName()).isEqualTo("동료");
        assertThat(member.getRole()).isEqualTo(MemberRole.MEMBER);
        assertThat(members.count()).isEqualTo(1);
    }

    @DisplayName("동시 프로필 생성은 한 건만 성공하고 나머지는 409로 응답한다")
    @Test
    void concurrentSubmissionsCreateOnlyOneProfile() throws Exception {
        // given
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> submit = () -> {
                start.await();
                return mvc.perform(post(path()).header("Authorization", "Bearer " + token)
                        .contentType("application/json").content(memberBody()))
                        .andReturn().getResponse().getStatus();
            };

            // when
            var first = pool.submit(submit);
            var second = pool.submit(submit);
            start.countDown();
            int firstStatus = first.get(10, TimeUnit.SECONDS);
            int secondStatus = second.get(10, TimeUnit.SECONDS);

            // then
            assertThat(java.util.List.of(firstStatus, secondStatus)).containsExactlyInAnyOrder(201, 409);
            assertThat(members.count()).isEqualTo(1);
        }
    }

    @DisplayName("이름·역할·파트 입력이 유효하지 않으면 프로필을 저장하지 않는다")
    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"displayName\":\" \",\"role\":\"OB\"}",
            "{\"displayName\":\"동료\",\"role\":\"UNKNOWN\"}",
            "{\"displayName\":\"동료\",\"role\":\"MEMBER\",\"part\":\"UNKNOWN\"}",
            "{\"displayName\":\"동료\",\"role\":\"MEMBER\"}",
            "{\"displayName\":\"동료\",\"role\":\"OB\",\"part\":\"BACKEND\"}"
    })
    void rejectsInvalidInput(String body) throws Exception {
        // given: prepare()에서 로그인 계정을 준비한다.

        // when
        var response = mvc.perform(post(path()).header("Authorization", "Bearer " + token)
                .contentType("application/json").content(body));

        // then
        response.andExpect(status().isBadRequest());
        assertThat(members.count()).isZero();
    }

    @DisplayName("이름 50자는 허용하고 51자는 거절한다")
    @Test
    void enforcesDisplayNameBoundary() throws Exception {
        // given
        String prefix = "{\"displayName\":\"";
        String suffix = "\",\"role\":\"OB\"}";

        // when
        var rejected = mvc.perform(post(path()).header("Authorization", "Bearer " + token)
                .contentType("application/json").content(prefix + "가".repeat(51) + suffix));
        var accepted = mvc.perform(post(path()).header("Authorization", "Bearer " + token)
                .contentType("application/json").content(prefix + "가".repeat(50) + suffix));

        // then
        rejected.andExpect(status().isBadRequest());
        accepted.andExpect(status().isCreated());
        assertThat(members.count()).isEqualTo(1);
    }

    @DisplayName("미인증 요청은 프로필을 생성하지 않는다")
    @Test
    void requiresAuthentication() throws Exception {
        // given
        String body = memberBody();

        // when
        var anonymous = mvc.perform(post(path()).contentType("application/json").content(body));
        // then
        anonymous.andExpect(status().isUnauthorized());
        assertThat(members.count()).isZero();
    }

    @DisplayName("내 프로필은 다른 계정의 프로필로 조회되지 않는다")
    @Test
    void scopesProfileToAuthenticatedUser() throws Exception {
        // given
        User otherUser = users.saveAndFlush(User.create("654321"));
        String otherToken = tokens.createAccessToken(otherUser.getId());

        // when
        var first = mvc.perform(post(path()).header("Authorization", "Bearer " + token)
                .contentType("application/json").content(memberBody()));
        var otherProfile = mvc.perform(get(path()).header("Authorization", "Bearer " + otherToken));

        // then
        first.andExpect(status().isCreated());
        otherProfile.andExpect(status().isOk()).andExpect(jsonPath("$.data.profileCompleted").value(false));
        assertThat(members.count()).isEqualTo(1);
        assertThat(members.existsByUserId(otherUser.getId())).isFalse();
    }

    private String path() { return "/api/members/me"; }
    private String memberBody() { return "{\"displayName\":\"동료\",\"role\":\"MEMBER\",\"part\":\"BACKEND\"}"; }
}
