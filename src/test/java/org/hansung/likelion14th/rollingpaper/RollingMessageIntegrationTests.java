package org.hansung.likelion14th.rollingpaper;

import java.util.*;
import java.util.concurrent.*;
import org.hansung.likelion14th.domain.member.entity.*;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.domain.rollingpaper.repository.RollingMessageRepository;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:rolling-send;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RollingMessageIntegrationTests {
    private static final String PATH = "/api/rolling-papers/messages";
    @Autowired MockMvc mvc;
    @Autowired RollingMessageRepository messages;
    @Autowired MemberRepository members;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    private User user;
    private String token;
    private int sequence;

    @BeforeEach
    void prepare() {
        messages.deleteAll(); members.deleteAll(); users.deleteAll();
        user = users.saveAndFlush(User.create("sender"));
        token = tokens.createAccessToken(user.getId());
        sequence = 0;
    }

    @DisplayName("14기 모든 역할은 메시지를 보내며 작성자는 저장하되 응답에 노출하지 않는다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void sendsAsEligibleRole(MemberRole role) throws Exception {
        // given
        var sender = createSender(role);
        var recipient = createRecipient(role);
        String body = body(UUID.randomUUID(), recipient.getId(), "  고마워!  ");

        // when
        var result = send(body);

        // then
        result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("GLOBAL_201"))
                .andExpect(jsonPath("$.data.messageId").isNumber())
                .andExpect(jsonPath("$.data.recipientMemberId").value(recipient.getId()))
                .andExpect(jsonPath("$.data.sentAt").isString())
                .andExpect(jsonPath("$.data.length()").value(4));
        var saved = messages.findAll().getFirst();
        assertThat(saved.getSenderId()).isEqualTo(sender.getId());
        assertThat(saved.getRecipientId()).isEqualTo(recipient.getId());
        assertThat(saved.getBody()).isEqualTo("고마워!");
        assertThat(saved.isAnonymous()).isTrue();
    }

    @DisplayName("300자는 저장하고 301자 또는 공백 본문은 거절한다")
    @Test
    void validatesBodyBoundary() throws Exception {
        // given
        createSender(MemberRole.MEMBER);
        var recipient = createRecipient(MemberRole.MEMBER);

        // when
        var blank = send(body(UUID.randomUUID(), recipient.getId(), "   "));
        var tooLong = send(body(UUID.randomUUID(), recipient.getId(), "가".repeat(301)));
        var boundary = send(body(UUID.randomUUID(), recipient.getId(), "가".repeat(300)));

        // then
        blank.andExpect(status().isBadRequest());
        tooLong.andExpect(status().isBadRequest());
        boundary.andExpect(status().isCreated());
        assertThat(messages.count()).isEqualTo(1);
        assertThat(messages.findAll().getFirst().getBody()).hasSize(300);
    }

    @DisplayName("같은 수신자와 본문이어도 새로운 요청 ID라면 추가 메시지로 저장한다")
    @Test
    void allowsRepeatedMessages() throws Exception {
        // given
        createSender(MemberRole.MEMBER);
        var recipient = createRecipient(MemberRole.MEMBER);

        // when
        var first = send(body(UUID.randomUUID(), recipient.getId(), "고마워"));
        var second = send(body(UUID.randomUUID(), recipient.getId(), "고마워"));

        // then
        first.andExpect(status().isCreated());
        second.andExpect(status().isCreated());
        assertThat(messages.count()).isEqualTo(2);
    }

    @DisplayName("동일 요청 재시도는 같은 메시지 ID와 최초 전송 시각을 반환한다")
    @Test
    void replaysSameRequest() throws Exception {
        // given
        createSender(MemberRole.MEMBER);
        var recipient = createRecipient(MemberRole.MEMBER);
        var key = UUID.randomUUID();
        send(body(key, recipient.getId(), "  고마워  ")).andExpect(status().isCreated());
        var saved = messages.findAll().getFirst();

        // when
        var result = send(body(key, recipient.getId(), "고마워"));

        // then
        result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.messageId").value(saved.getId()));
        assertThat(messages.count()).isEqualTo(1);
        assertThat(messages.findAll().getFirst().getCreatedAt()).isEqualTo(saved.getCreatedAt());
    }

    @DisplayName("요청 ID를 다른 본문·수신자·작성자·익명 여부로 재사용하면 기존 정보를 노출하지 않고 거절한다")
    @ParameterizedTest
    @ValueSource(strings = {"body", "recipient", "sender", "anonymous"})
    void rejectsRequestIdConflict(String change) throws Exception {
        // given
        createSender(MemberRole.MEMBER);
        var recipient = createRecipient(MemberRole.MEMBER);
        var key = UUID.randomUUID();
        send(body(key, recipient.getId(), "최초")).andExpect(status().isCreated());
        Long target = recipient.getId();
        String content = "최초";
        if (change.equals("body")) content = "변경";
        if (change.equals("recipient")) target = createRecipient(MemberRole.MEMBER).getId();
        if (change.equals("sender")) {
            var account = users.saveAndFlush(User.create("other-sender"));
            members.saveAndFlush(Member.create(account, "동명이인", 14, MemberRole.MEMBER, Part.BACKEND));
            token = tokens.createAccessToken(account.getId());
        }

        // when
        var result = send(body(key, target, content, !change.equals("anonymous")));

        // then
        result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROLLING_409_1"))
                .andExpect(jsonPath("$.data.messageId").doesNotExist());
        assertThat(messages.count()).isEqualTo(1);
        assertThat(messages.findAll().getFirst().getBody()).isEqualTo("최초");
    }

    @DisplayName("동시 재시도는 한 건만 저장하고 모두 같은 결과를 반환한다")
    @Test
    void concurrentIdenticalRequest() throws Exception {
        // given
        createSender(MemberRole.MEMBER);
        var recipient = createRecipient(MemberRole.MEMBER);
        String body = body(UUID.randomUUID(), recipient.getId(), "동시 전송");
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<String> action = () -> {
                start.await();
                return send(body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            };

            // when
            var first = pool.submit(action);
            var second = pool.submit(action);
            start.countDown();
            String firstResult = first.get(10, TimeUnit.SECONDS);
            String secondResult = second.get(10, TimeUnit.SECONDS);

            // then
            assertThat(messages.count()).isEqualTo(1);
            Long id = messages.findAll().getFirst().getId();
            assertThat(firstResult).contains("\"messageId\":" + id);
            assertThat(secondResult).contains("\"messageId\":" + id);
        }
    }

    @DisplayName("같은 요청 ID의 다른 본문을 동시에 보내면 한 건 성공하고 한 건 충돌한다")
    @Test
    void concurrentDifferentRequest() throws Exception {
        // given
        createSender(MemberRole.MEMBER);
        var recipient = createRecipient(MemberRole.MEMBER);
        var key = UUID.randomUUID();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> firstAction = () -> { start.await(); return send(body(key, recipient.getId(), "첫째")).andReturn().getResponse().getStatus(); };
            Callable<Integer> secondAction = () -> { start.await(); return send(body(key, recipient.getId(), "둘째")).andReturn().getResponse().getStatus(); };

            // when
            var first = pool.submit(firstAction);
            var second = pool.submit(secondAction);
            start.countDown();
            var statuses = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));

            // then
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
            assertThat(messages.count()).isEqualTo(1);
        }
    }

    @DisplayName("OB와 프로필 미생성 발신자의 전송을 거절한다")
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsIneligibleSender(boolean ob) throws Exception {
        // given
        if (ob) createSender(MemberRole.OB);
        var recipient = createRecipient(MemberRole.MEMBER);

        // when
        var result = send(body(UUID.randomUUID(), recipient.getId(), "메시지"));

        // then
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_403"));
        assertThat(messages.count()).isZero();
    }

    @DisplayName("본인·OB·존재하지 않는 회원을 수신자로 지정할 수 없다")
    @ParameterizedTest
    @ValueSource(strings = {"self", "ob", "missing"})
    void rejectsInvalidRecipient(String type) throws Exception {
        // given
        var sender = createSender(MemberRole.MEMBER);
        Long recipient = type.equals("self") ? sender.getId() : type.equals("ob") ? createRecipient(MemberRole.OB).getId() : 999999L;
        int expectedStatus = type.equals("self") ? 400 : type.equals("ob") ? 403 : 404;

        // when
        var result = send(body(UUID.randomUUID(), recipient, "메시지"));

        // then
        result.andExpect(status().is(expectedStatus));
        assertThat(messages.count()).isZero();
    }

    @DisplayName("필수값 누락과 잘못된 UUID 또는 수신자 ID를 거절한다")
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"requestId\":\"invalid\",\"recipientMemberId\":1,\"body\":\"메시지\"}", "{\"requestId\":\"123e4567-e89b-42d3-a456-426614174000\",\"recipientMemberId\":0,\"body\":\"메시지\"}"})
    void rejectsInvalidBody(String body) throws Exception {
        // given
        createSender(MemberRole.MEMBER);

        // when
        var result = send(body);

        // then
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_400_2"));
        assertThat(messages.count()).isZero();
    }

    @DisplayName("미인증 메시지 전송을 거절한다")
    @Test
    void rejectsUnauthenticated() throws Exception {
        // given
        var recipient = createRecipient(MemberRole.MEMBER);
        var request = post(PATH).contentType("application/json").content(body(UUID.randomUUID(), recipient.getId(), "메시지"));

        // when
        var result = mvc.perform(request);

        // then
        result.andExpect(status().isUnauthorized());
        assertThat(messages.count()).isZero();
    }

    @DisplayName("익명·실명 선택을 그대로 저장하고 재시도 결과에도 반영한다")
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void preservesAnonymousChoice(boolean anonymous) throws Exception {
        // given
        createSender(MemberRole.MEMBER);
        var recipient = createRecipient(MemberRole.MEMBER);
        String body = body(UUID.randomUUID(), recipient.getId(), "메시지", anonymous);

        // when
        var first = send(body);
        var retry = send(body);

        // then
        first.andExpect(status().isCreated()).andExpect(jsonPath("$.data.anonymous").value(anonymous));
        retry.andExpect(status().isCreated()).andExpect(jsonPath("$.data.anonymous").value(anonymous));
        assertThat(messages.count()).isEqualTo(1);
        assertThat(messages.findAll().getFirst().isAnonymous()).isEqualTo(anonymous);
    }

    @DisplayName("익명 여부를 생략하거나 null로 보내면 저장하지 않는다")
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void requiresAnonymousChoice(boolean missing) throws Exception {
        // given
        createSender(MemberRole.MEMBER);
        var recipient = createRecipient(MemberRole.MEMBER);
        String body = body(UUID.randomUUID(), recipient.getId(), "메시지");
        body = missing ? body.replace(",\"anonymous\":true", "")
                : body.replace("\"anonymous\":true", "\"anonymous\":null");

        // when
        var result = send(body);

        // then
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_400_2"));
        assertThat(messages.count()).isZero();
    }

    private Member createSender(MemberRole role) {
        return members.saveAndFlush(Member.create(user, "동명이인", role == MemberRole.OB ? null : 14,
                role, role == MemberRole.OB ? null : Part.BACKEND));
    }
    private Member createRecipient(MemberRole role) {
        var account = users.saveAndFlush(User.create("recipient-" + ++sequence));
        return members.saveAndFlush(Member.create(account, "동명이인", role == MemberRole.OB ? null : 14,
                role, role == MemberRole.OB ? null : Part.BACKEND));
    }
    private String body(UUID requestId, Long recipient, String content) {
        return body(requestId, recipient, content, true);
    }
    private String body(UUID requestId, Long recipient, String content, boolean anonymous) {
        return "{\"requestId\":\"" + requestId + "\",\"recipientMemberId\":" + recipient + ",\"body\":\"" + content + "\",\"anonymous\":" + anonymous + "}";
    }
    private ResultActions send(String body) throws Exception {
        return mvc.perform(post(PATH).header("Authorization", "Bearer " + token).contentType("application/json").content(body));
    }
}
