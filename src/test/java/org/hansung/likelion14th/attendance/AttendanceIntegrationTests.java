package org.hansung.likelion14th.attendance;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.hansung.likelion14th.domain.attendance.repository.ObResponseRepository;
import org.hansung.likelion14th.domain.member.entity.Member;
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
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:attendance;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AttendanceIntegrationTests {
    private static final String PATH = "/api/attendance/me";
    @Autowired MockMvc mvc;
    @Autowired ObResponseRepository responses;
    @Autowired MemberRepository members;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    private User user;
    private String token;

    @BeforeEach
    void prepare() {
        responses.deleteAll();
        members.deleteAll();
        users.deleteAll();
        user = users.saveAndFlush(User.create("attendance-user"));
        token = tokens.createAccessToken(user.getId());
    }

    @DisplayName("참석·지각·불참 응답을 저장하며 별도 입력 이름과 기수는 프로필을 변경하지 않는다")
    @ParameterizedTest
    @ValueSource(strings = {"on-time", "late", "absent"})
    void submitsValidResponse(String scenario) throws Exception {
        // given
        var member = createMember(MemberRole.OB);
        String attendance = scenario.equals("absent") ? "ABSENT" : "ATTEND";
        boolean late = scenario.equals("late");
        String arrival = late ? "\"2026-12-18T19:00:00\"" : "null";
        String body = """
                {"name":"  별도 이름  ","cohort":12,"attendance":"%s","late":%s,"expectedArrivalAt":%s}
                """.formatted(attendance, late, arrival);

        // when
        var result = submit(body);

        // then
        result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("GLOBAL_201"))
                .andExpect(jsonPath("$.data.name").value("별도 이름"))
                .andExpect(jsonPath("$.data.attendance").value(attendance))
                .andExpect(jsonPath("$.data.late").value(late))
                .andExpect(jsonPath("$.data.responseId").isNumber())
                .andExpect(jsonPath("$.data.submittedAt").isString());
        var saved = responses.findAll().getFirst();
        assertThat(saved.getMemberId()).isEqualTo(member.getId());
        assertThat(saved.getCohort()).isEqualTo(12);
        assertThat(saved.getName()).isEqualTo("별도 이름");
        if (late) {
            assertThat(saved.getExpectedArrivalAt()).isEqualTo(java.time.LocalDateTime.of(2026, 12, 18, 19, 0));
        } else {
            assertThat(saved.getExpectedArrivalAt()).isNull();
        }
        var profile = members.findById(member.getId()).orElseThrow();
        assertThat(profile.getDisplayName()).isEqualTo("프로필 이름");
        assertThat(profile.getCohort()).isNull();
    }

    @DisplayName("재제출은 409로 거절하고 최초 응답을 유지한다")
    @Test
    void rejectsDuplicate() throws Exception {
        // given
        createMember(MemberRole.OB);
        submit(validBody()).andExpect(status().isCreated());

        // when
        var result = submit(validBody().replace("참석자", "변경 이름"));

        // then
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ATTENDANCE_409_1"));
        assertThat(responses.count()).isEqualTo(1);
        assertThat(responses.findAll().getFirst().getName()).isEqualTo("참석자");
    }

    @DisplayName("동시에 제출해도 한 건만 저장하고 나머지는 409로 응답한다")
    @Test
    void rejectsConcurrentDuplicate() throws Exception {
        // given
        createMember(MemberRole.OB);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> action = () -> {
                start.await();
                return submit(validBody()).andReturn().getResponse().getStatus();
            };

            // when
            var first = pool.submit(action);
            var second = pool.submit(action);
            start.countDown();
            var statuses = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));

            // then
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
            assertThat(responses.count()).isEqualTo(1);
        }
    }

    @DisplayName("불참·지각·도착 시간의 잘못된 조합은 저장하지 않는다")
    @ParameterizedTest
    @ValueSource(strings = {
            "\"attendance\":\"ABSENT\",\"late\":true,\"expectedArrivalAt\":\"2026-12-18T19:00:00\"",
            "\"attendance\":\"ABSENT\",\"late\":false,\"expectedArrivalAt\":\"2026-12-18T19:00:00\"",
            "\"attendance\":\"ATTEND\",\"late\":true",
            "\"attendance\":\"ATTEND\",\"late\":false,\"expectedArrivalAt\":\"2026-12-18T19:00:00\""
    })
    void rejectsInconsistentArrival(String fields) throws Exception {
        // given
        createMember(MemberRole.OB);
        String body = "{\"name\":\"참석자\",\"cohort\":12," + fields + "}";

        // when
        var result = submit(body);

        // then
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ATTENDANCE_400_1"));
        assertThat(responses.count()).isZero();
    }

    @DisplayName("필수값 누락·잘못된 enum·기수·날짜·이름은 400으로 거절한다")
    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"name\":\" \",\"cohort\":12,\"attendance\":\"ATTEND\",\"late\":false}",
            "{\"name\":\"동료\",\"cohort\":0,\"attendance\":\"ATTEND\",\"late\":false}",
            "{\"name\":\"동료\",\"cohort\":12,\"attendance\":\"UNKNOWN\",\"late\":false}",
            "{\"name\":\"동료\",\"cohort\":12,\"attendance\":\"ATTEND\"}",
            "{\"name\":\"동료\",\"cohort\":12,\"attendance\":\"ATTEND\",\"late\":true,\"expectedArrivalAt\":\"invalid\"}"
    })
    void rejectsInvalidInput(String body) throws Exception {
        // given
        createMember(MemberRole.OB);

        // when
        var result = submit(body);

        // then
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_400_2"));
        assertThat(responses.count()).isZero();
    }

    @DisplayName("이름 50자는 허용하고 51자는 거절한다")
    @Test
    void validatesNameLength() throws Exception {
        // given
        createMember(MemberRole.OB);

        // when
        var tooLong = submit(validBody().replace("참석자", "가".repeat(51)));
        var boundary = submit(validBody().replace("참석자", "가".repeat(50)));

        // then
        tooLong.andExpect(status().isBadRequest());
        boundary.andExpect(status().isCreated());
        assertThat(responses.count()).isEqualTo(1);
    }

    @DisplayName("OB 외 모든 역할의 참석 응답 제출을 거절한다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonOb(MemberRole role) throws Exception {
        // given
        createMember(role);

        // when
        var result = submit(validBody());

        // then
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("GLOBAL_403"));
        assertThat(responses.count()).isZero();
    }

    @DisplayName("프로필이 없는 로그인 사용자의 제출을 거절한다")
    @Test
    void rejectsMissingProfile() throws Exception {
        // given
        String body = validBody();

        // when
        var result = submit(body);

        // then
        result.andExpect(status().isForbidden());
        assertThat(responses.count()).isZero();
    }

    @DisplayName("미인증 사용자의 제출을 거절한다")
    @Test
    void rejectsUnauthenticated() throws Exception {
        // given
        var request = post(PATH).contentType("application/json").content(validBody());

        // when
        var result = mvc.perform(request);

        // then
        result.andExpect(status().isUnauthorized());
        assertThat(responses.count()).isZero();
    }

    @DisplayName("제출한 OB는 자신의 참석 응답과 제출 완료 상태를 조회한다")
    @Test
    void readsOwnSubmission() throws Exception {
        // given
        createMember(MemberRole.OB);
        submit(validBody()).andExpect(status().isCreated());
        var saved = responses.findAll().getFirst();

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + token));

        // then
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("GLOBAL_200"))
                .andExpect(jsonPath("$.data.submitted").value(true))
                .andExpect(jsonPath("$.data.response.responseId").value(saved.getId()))
                .andExpect(jsonPath("$.data.response.name").value("참석자"))
                .andExpect(jsonPath("$.data.response.cohort").value(12))
                .andExpect(jsonPath("$.data.response.attendance").value("ATTEND"))
                .andExpect(jsonPath("$.data.response.late").value(false))
                .andExpect(jsonPath("$.data.response.expectedArrivalAt").value(nullValue()))
                .andExpect(jsonPath("$.data.response.submittedAt").isString());
    }

    @DisplayName("미제출 OB는 다른 회원의 응답이 있어도 자신의 미제출 상태를 조회한다")
    @Test
    void returnsNotSubmittedWithoutExposingOthers() throws Exception {
        // given
        createMember(MemberRole.OB);
        submit(validBody()).andExpect(status().isCreated());
        var otherUser = users.saveAndFlush(User.create("other-ob"));
        members.saveAndFlush(Member.create(otherUser, "다른 OB", null, MemberRole.OB, null));
        var otherToken = tokens.createAccessToken(otherUser.getId());

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + otherToken));

        // then
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submitted").value(false))
                .andExpect(jsonPath("$.data.response").value(nullValue()));
        assertThat(responses.count()).isEqualTo(1);
    }

    @DisplayName("OB 외 모든 역할은 내 참석 응답을 조회할 수 없다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonObRead(MemberRole role) throws Exception {
        // given
        createMember(role);

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + token));

        // then
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("GLOBAL_403"));
    }

    @DisplayName("프로필 미생성은 미제출 상태가 아니라 접근 거절로 처리한다")
    @Test
    void rejectsReadWithoutProfile() throws Exception {
        // given
        var request = get(PATH).header("Authorization", "Bearer " + token);

        // when
        var result = mvc.perform(request);

        // then
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("GLOBAL_403"));
    }

    @DisplayName("미인증 사용자의 내 참석 응답 조회를 거절한다")
    @Test
    void rejectsUnauthenticatedRead() throws Exception {
        // given
        var request = get(PATH);

        // when
        var result = mvc.perform(request);

        // then
        result.andExpect(status().isUnauthorized());
    }

    private Member createMember(MemberRole role) {
        boolean ob = role == MemberRole.OB;
        return members.saveAndFlush(Member.create(user, "프로필 이름", ob ? null : 14,
                role, ob ? null : Part.BACKEND));
    }

    private ResultActions submit(String body) throws Exception {
        return mvc.perform(post(PATH).header("Authorization", "Bearer " + token)
                .contentType("application/json").content(body));
    }

    private String validBody() {
        return """
                {"name":"참석자","cohort":12,"attendance":"ATTEND","late":false}
                """;
    }
}
