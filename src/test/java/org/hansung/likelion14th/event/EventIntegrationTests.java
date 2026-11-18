package org.hansung.likelion14th.event;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.hansung.likelion14th.domain.member.entity.Member;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.entity.Part;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:event-info;DB_CLOSE_DELAY=-1",
        "app.event.location="
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EventIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired MemberRepository members;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    private User user;
    private String token;

    @BeforeEach
    void prepare() {
        members.deleteAll();
        users.deleteAll();
        user = users.saveAndFlush(User.create("event-reader"));
        token = tokens.createAccessToken(user.getId());
    }

    @DisplayName("OB는 행사 안내를 조회하며 미정 장소는 null로 반환한다")
    @Test
    void readsInvitationAsOb() throws Exception {
        // given
        members.saveAndFlush(Member.create(user, "동료", null, MemberRole.OB, null));
        var request = get("/api/event").header("Authorization", "Bearer " + token);

        // when
        var response = mvc.perform(request);

        // then
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("GLOBAL_200"))
                .andExpect(jsonPath("$.data.title").value("14기 멋밤 행사 안내"))
                .andExpect(jsonPath("$.data.startsAt").value("2026-12-18T18:00:00"))
                .andExpect(jsonPath("$.data.location").value(nullValue()))
                .andExpect(jsonPath("$.data.fee").value(15000))
                .andExpect(jsonPath("$.data.bankName").value("토스뱅크"))
                .andExpect(jsonPath("$.data.accountNumber").value("1000-0546-1858"));
    }

    @DisplayName("미인증 사용자는 행사 안내를 조회할 수 없다")
    @Test
    void rejectsUnauthenticatedRequest() throws Exception {
        // given
        var request = get("/api/event");

        // when
        var response = mvc.perform(request);

        // then
        response.andExpect(status().isUnauthorized());
    }

    @DisplayName("OB 외 모든 역할은 행사 안내 조회가 거절된다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonOb(MemberRole role) throws Exception {
        // given
        members.saveAndFlush(Member.create(user, "동료", 14, role, Part.BACKEND));
        var request = get("/api/event").header("Authorization", "Bearer " + token);

        // when
        var response = mvc.perform(request);

        // then
        response.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("GLOBAL_403"))
                .andExpect(jsonPath("$.data.accountNumber").doesNotExist());
    }

    @DisplayName("로그인했더라도 프로필이 없으면 행사 안내 조회가 거절된다")
    @Test
    void rejectsMissingProfile() throws Exception {
        // given
        var request = get("/api/event").header("Authorization", "Bearer " + token);

        // when
        var response = mvc.perform(request);

        // then
        response.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("GLOBAL_403"));
    }
}
