package org.hansung.likelion14th.award;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import org.hansung.likelion14th.domain.award.entity.*;
import org.hansung.likelion14th.domain.award.repository.*;
import org.hansung.likelion14th.domain.member.entity.*;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:award-vote;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AwardVoteIntegrationTests {
    private static final String PATH = "/api/awards/votes/me";
    private static final Instant START = Instant.parse("2026-11-21T15:00:00Z");
    private static final long VOTING_SECONDS = Duration.between(START, Instant.parse("2026-12-18T09:00:00Z")).getSeconds();
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired MemberRepository members;
    @Autowired AwardCategoryRepository categories;
    @Autowired AwardCandidateRepository candidates;
    @Autowired BallotRepository ballots;
    @MockitoSpyBean BallotAnswerRepository answers;
    @Autowired JwtTokenProvider tokens;
    @MockitoBean(name = "jwtClock") Clock clock;
    private User user;
    private List<AwardCategory> categoryList;

    @BeforeEach
    void prepare() {
        when(clock.instant()).thenReturn(START);
        answers.deleteAll(); ballots.deleteAll(); candidates.deleteAll(); categories.deleteAll();
        members.deleteAll(); users.deleteAll();
        user = users.saveAndFlush(User.create("award-voter"));
        categoryList = IntStream.rangeClosed(1, 7).mapToObj(i ->
                categories.saveAndFlush(AwardCategory.create("부문" + i, "설명", i))).toList();
        candidates.saveAndFlush(AwardCandidate.create("본인", null));
        for (int i = 1; i < 34; i++) candidates.saveAndFlush(AwardCandidate.create("후보" + i, CandidatePart.BACKEND));
    }

    @DisplayName("14기 모든 역할은 본인을 여러 부문에 선택해 일괄 제출할 수 있다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void submitsForEveryEligibleRole(MemberRole role) throws Exception {
        // given
        var member = createMember(role);
        String body = body("  본인  ");

        // when
        var result = submit(body);

        // then
        result.andExpect(status().isCreated()).andExpect(jsonPath("$.data.submitted").value(true));
        assertThat(ballots.findAll()).singleElement().satisfies(b -> assertThat(b.getVoterId()).isEqualTo(member.getId()));
        assertThat(answers.count()).isEqualTo(7);
        var ownId = candidates.findAll().stream().filter(c -> c.getName().equals("본인")).findFirst().orElseThrow().getId();
        assertThat(answers.findAll()).allSatisfy(a -> assertThat(a.getCandidateId()).isEqualTo(ownId));
    }

    @DisplayName("미등록 이름과 내부 공백이 다른 이름은 전체 제출을 거절한다")
    @ParameterizedTest
    @ValueSource(strings = {"없는후보", "본 인"})
    void rejectsUnknownName(String name) throws Exception {
        // given
        createMember(MemberRole.MEMBER);

        // when
        var result = submit(body(name));

        // then
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AWARD_400_2"));
        assertEmptyVotes();
    }

    @DisplayName("부문 중복과 미등록 부문은 전체 제출을 거절한다")
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsInvalidCategories(boolean duplicate) throws Exception {
        // given
        createMember(MemberRole.MEMBER);
        String body = body("본인").replace("\"categoryId\":" + categoryList.get(0).getId() + ",",
                "\"categoryId\":" + (duplicate ? categoryList.get(1).getId() : 999999L) + ",");

        // when
        var result = submit(body);

        // then
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AWARD_400_1"));
        assertEmptyVotes();
    }

    @DisplayName("부문 수·필수값·빈 이름이 잘못되면 저장하지 않는다")
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"answers\":[]}", "{\"answers\":[null,null,null,null,null,null,null]}", "blank", "missing-id"})
    void rejectsInvalidBody(String body) throws Exception {
        // given
        createMember(MemberRole.MEMBER);
        if (body.equals("blank")) body = body(" ");
        if (body.equals("missing-id")) body = body("본인").replaceAll("\"categoryId\":\\d+,", "");

        // when
        var result = submit(body);

        // then
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_400_2"));
        assertEmptyVotes();
    }

    @DisplayName("시작 직전과 마감 시각 이후에는 제출할 수 없다")
    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void rejectsOutsidePeriod(long seconds) throws Exception {
        // given
        createMember(MemberRole.MEMBER);
        when(clock.instant()).thenReturn(START.plusSeconds(seconds < 0 ? seconds : VOTING_SECONDS + seconds));

        // when
        var result = submit(body("본인"));

        // then
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AWARD_403_1"));
        assertEmptyVotes();
    }

    @DisplayName("마감 직전에는 제출할 수 있다")
    @Test
    void acceptsJustBeforeEnd() throws Exception {
        // given
        createMember(MemberRole.MEMBER);
        when(clock.instant()).thenReturn(START.plusSeconds(VOTING_SECONDS - 1));

        // when
        var result = submit(body("본인"));

        // then
        result.andExpect(status().isCreated());
    }

    @DisplayName("재제출은 409로 거절하며 최초 선택을 유지한다")
    @Test
    void rejectsResubmission() throws Exception {
        // given
        createMember(MemberRole.MEMBER);
        submit(body("본인")).andExpect(status().isCreated());
        var firstIds = answers.findAll().stream().map(BallotAnswer::getCandidateId).toList();

        // when
        var result = submit(body("후보1"));

        // then
        result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AWARD_409_1"));
        assertThat(ballots.count()).isEqualTo(1);
        assertThat(answers.findAll().stream().map(BallotAnswer::getCandidateId).toList()).containsExactlyInAnyOrderElementsOf(firstIds);
    }

    @DisplayName("동시 제출은 한 투표지만 저장하고 나머지는 409로 응답한다")
    @Test
    void concurrentSubmissions() throws Exception {
        // given
        createMember(MemberRole.MEMBER);
        var start = new CountDownLatch(1);
        String body = body("본인");
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> action = () -> { start.await(); return submit(body).andReturn().getResponse().getStatus(); };

            // when
            var first = pool.submit(action);
            var second = pool.submit(action);
            start.countDown();
            var statuses = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));

            // then
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
            assertThat(ballots.count()).isEqualTo(1);
            assertThat(answers.count()).isEqualTo(7);
        }
    }

    @DisplayName("답변 저장 후 오류가 발생하면 투표지와 답변을 모두 롤백한다")
    @Test
    void rollsBackEntireVote() throws Exception {
        // given
        createMember(MemberRole.MEMBER);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("forced persistence failure");
        }).when(answers).saveAllAndFlush(any());

        // when
        var result = submit(body("본인"));

        // then
        result.andExpect(status().isInternalServerError());
        assertEmptyVotes();
    }

    @DisplayName("OB 또는 프로필이 없는 계정은 투표할 수 없다")
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsUnauthorizedRole(boolean ob) throws Exception {
        // given
        if (ob) createMember(MemberRole.OB);

        // when
        var result = submit(body("본인"));

        // then
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_403"));
        assertEmptyVotes();
    }

    @DisplayName("인증하지 않은 투표 요청은 거절한다")
    @Test
    void rejectsNoToken() throws Exception {
        // given
        var request = post(PATH).contentType("application/json").content(body("본인"));

        // when
        var result = mvc.perform(request);

        // then
        result.andExpect(status().isUnauthorized());
        assertEmptyVotes();
    }

    @DisplayName("후보 명단이 준비되지 않았으면 투표를 저장하지 않는다")
    @Test
    void rejectsIncompleteCatalog() throws Exception {
        // given
        createMember(MemberRole.MEMBER);
        candidates.deleteAll();

        // when
        var result = submit(body("본인"));

        // then
        result.andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AWARD_503_1"));
        assertEmptyVotes();
    }

    @DisplayName("14기 모든 역할은 투표 기간 밖에서도 미제출 상태를 조회한다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void readsNotSubmittedOutsidePeriod(MemberRole role) throws Exception {
        // given
        createMember(role);
        when(clock.instant()).thenReturn(START.minusSeconds(1));

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + tokens.createAccessToken(user.getId())));

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data.submitted").value(false));
        assertEmptyVotes();
    }

    @DisplayName("마감 후에도 제출 상태만 반환하고 선택 내용은 노출하지 않는다")
    @Test
    void readsSubmittedAfterDeadline() throws Exception {
        // given
        createMember(MemberRole.MEMBER);
        submit(body("본인")).andExpect(status().isCreated());
        when(clock.instant()).thenReturn(START.plusSeconds(VOTING_SECONDS));

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + tokens.createAccessToken(user.getId())));

        // then
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("GLOBAL_200"))
                .andExpect(jsonPath("$.data.submitted").value(true))
                .andExpect(jsonPath("$.data.length()").value(1));
        assertThat(ballots.count()).isEqualTo(1);
        assertThat(answers.count()).isEqualTo(7);
    }

    @DisplayName("동명이인 회원의 투표는 본인의 제출 상태에 영향을 주지 않는다")
    @Test
    void distinguishesMembersWithSameName() throws Exception {
        // given
        createMember(MemberRole.MEMBER);
        submit(body("본인")).andExpect(status().isCreated());
        var other = users.saveAndFlush(User.create("same-name-user"));
        members.saveAndFlush(Member.create(other, "본인", 14, MemberRole.MEMBER, Part.BACKEND));

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + tokens.createAccessToken(other.getId())));

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data.submitted").value(false));
    }

    @DisplayName("OB와 프로필 미생성 계정은 제출 여부를 조회할 수 없다")
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsIneligibleStatusRead(boolean ob) throws Exception {
        // given
        if (ob) createMember(MemberRole.OB);

        // when
        var result = mvc.perform(get(PATH).header("Authorization", "Bearer " + tokens.createAccessToken(user.getId())));

        // then
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_403"));
    }

    @DisplayName("미인증 요청은 투표 제출 여부를 조회할 수 없다")
    @Test
    void rejectsUnauthenticatedStatusRead() throws Exception {
        // given
        var request = get(PATH);

        // when
        var result = mvc.perform(request);

        // then
        result.andExpect(status().isUnauthorized());
    }

    private Member createMember(MemberRole role) {
        return members.saveAndFlush(Member.create(user, "본인", role == MemberRole.OB ? null : 14,
                role, role == MemberRole.OB ? null : Part.BACKEND));
    }
    private String body(String name) {
        return "{\"answers\":[" + String.join(",", categoryList.stream().map(c ->
                "{\"categoryId\":" + c.getId() + ",\"name\":\"" + name + "\"}").toList()) + "]}";
    }
    private ResultActions submit(String body) throws Exception {
        return mvc.perform(post(PATH).header("Authorization", "Bearer " + tokens.createAccessToken(user.getId()))
                .contentType("application/json").content(body));
    }
    private void assertEmptyVotes() {
        assertThat(ballots.count()).isZero();
        assertThat(answers.count()).isZero();
    }
}
