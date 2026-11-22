package org.hansung.likelion14th.rollingpaper;

import java.time.LocalDateTime;
import java.util.UUID;
import org.hansung.likelion14th.domain.member.entity.*;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.domain.rollingpaper.entity.RollingMessage;
import org.hansung.likelion14th.domain.rollingpaper.repository.RollingMessageRepository;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:rolling-received;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReceivedRollingMessagesIntegrationTests {
    private static final String PATH = "/api/rolling-papers/messages/me";
    @Autowired MockMvc mvc;
    @Autowired RollingMessageRepository messages;
    @Autowired MemberRepository members;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    @Autowired JdbcTemplate jdbc;
    private User user;
    private String token;

    @BeforeEach
    void prepare() {
        messages.deleteAll(); members.deleteAll(); users.deleteAll();
        user = users.saveAndFlush(User.create("recipient"));
        token = tokens.createAccessToken(user.getId());
    }

    @DisplayName("14기 모든 역할은 받은 메시지가 없으면 개수 0과 빈 목록을 조회한다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void readsEmptyInbox(MemberRole role) throws Exception {
        // given
        createMe(role);

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + token));

        // then
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(0))
                .andExpect(jsonPath("$.data.messages").isEmpty());
    }

    @DisplayName("받은 본문 전체와 개수를 최신순으로 반환하고 익명 작성자 정보는 숨긴다")
    @Test
    void readsAllMessagesWithPrivacyAndStableOrder() throws Exception {
        // given
        var me = createMe(MemberRole.MEMBER);
        var otherUser = users.saveAndFlush(User.create("other"));
        var other = members.saveAndFlush(Member.create(otherUser, "동료 이름", 14, MemberRole.MEMBER, Part.DESIGN));
        var oldest = messages.saveAndFlush(RollingMessage.create(other, me, "오래된 본문", false, UUID.randomUUID()));
        var middle = messages.saveAndFlush(RollingMessage.create(other, me, "가".repeat(300), false, UUID.randomUUID()));
        var latest = messages.saveAndFlush(RollingMessage.create(other, me, "익명 본문", true, UUID.randomUUID()));
        messages.saveAndFlush(RollingMessage.create(me, other, "다른 회원이 받은 메시지", false, UUID.randomUUID()));
        jdbc.update("update rolling_messages set created_at = ? where id = ?", LocalDateTime.of(2026, 11, 22, 17, 0), oldest.getId());
        jdbc.update("update rolling_messages set created_at = ? where id in (?, ?)", LocalDateTime.of(2026, 11, 22, 18, 0), middle.getId(), latest.getId());

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + token));

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.code").value("GLOBAL_200"))
                .andExpect(jsonPath("$.data.count").value(3))
                .andExpect(jsonPath("$.data.messages.length()").value(3))
                .andExpect(jsonPath("$.data.messages[0].messageId").value(latest.getId()))
                .andExpect(jsonPath("$.data.messages[0].anonymous").value(true))
                .andExpect(jsonPath("$.data.messages[0].senderName").value(nullValue()))
                .andExpect(jsonPath("$.data.messages[0].body").value("익명 본문"))
                .andExpect(jsonPath("$.data.messages[0].length()").value(5))
                .andExpect(jsonPath("$.data.messages[1].messageId").value(middle.getId()))
                .andExpect(jsonPath("$.data.messages[1].body").value("가".repeat(300)))
                .andExpect(jsonPath("$.data.messages[1].anonymous").value(false))
                .andExpect(jsonPath("$.data.messages[1].senderName").value("동료 이름"))
                .andExpect(jsonPath("$.data.messages[2].messageId").value(oldest.getId()))
                .andExpect(jsonPath("$.data.messages[2].sentAt").value("2026-11-22T17:00:00"));
    }

    @DisplayName("이름이 같은 다른 회원의 받은 메시지는 노출하지 않는다")
    @Test
    void isolatesNamesakeInbox() throws Exception {
        // given
        var me = createMe(MemberRole.MEMBER);
        var otherUser = users.saveAndFlush(User.create("namesake"));
        var other = members.saveAndFlush(Member.create(otherUser, me.getDisplayName(), 14, MemberRole.MEMBER, Part.BACKEND));
        messages.saveAndFlush(RollingMessage.create(me, other, "타인의 메시지", false, UUID.randomUUID()));

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + token));

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data.count").value(0))
                .andExpect(jsonPath("$.data.messages").isEmpty());
    }

    @DisplayName("OB와 프로필 미생성 계정은 받은 메시지를 조회할 수 없다")
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsIneligibleReader(boolean ob) throws Exception {
        // given
        if (ob) createMe(MemberRole.OB);

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + token));

        // then
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_403"));
    }

    @DisplayName("미인증 요청은 받은 메시지를 조회할 수 없다")
    @Test
    void rejectsUnauthenticated() throws Exception {
        // given
        var request = get(PATH);

        // when
        var result = mvc.perform(request);

        // then
        result.andExpect(status().isUnauthorized());
    }

    private Member createMe(MemberRole role) {
        return members.saveAndFlush(Member.create(user, "내 이름", role == MemberRole.OB ? null : 14,
                role, role == MemberRole.OB ? null : Part.BACKEND));
    }
}
