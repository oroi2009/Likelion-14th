package org.hansung.likelion14th.project;

import java.time.*;
import java.util.List;
import java.util.concurrent.*;
import org.hansung.likelion14th.domain.member.entity.*;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.domain.project.entity.Project;
import org.hansung.likelion14th.domain.project.repository.*;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:project-vote;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProjectVoteIntegrationTests {
    private static final String PATH = "/api/projects/votes/me";
    private static final Instant START = Instant.parse("2026-11-21T15:00:00Z");
    private static final Instant END = Instant.parse("2026-12-18T09:00:00Z");
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired MemberRepository members;
    @Autowired ProjectRepository projects;
    @Autowired ProjectVoteRepository votes;
    @Autowired JwtTokenProvider tokens;
    @MockitoBean(name = "jwtClock") Clock clock;
    private User user;
    private Project project;

    @BeforeEach
    void prepare() {
        when(clock.instant()).thenReturn(START);
        votes.deleteAll(); projects.deleteAll(); members.deleteAll(); users.deleteAll();
        user = users.saveAndFlush(User.create("ob-voter"));
        project = projects.saveAndFlush(Project.create("작품", "요약", "설명", 0));
    }

    @DisplayName("OB는 시작 시각부터 프로젝트 한 개에 투표하며 회원 ID로 연결된다")
    @Test
    void submitsAtStart() throws Exception {
        // given
        var member = createMember(MemberRole.OB);
        // when
        var result = submit(body(project.getId()));
        // then
        result.andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("GLOBAL_201"))
                .andExpect(jsonPath("$.data.projectId").value(project.getId()))
                .andExpect(jsonPath("$.data.submitted").value(true))
                .andExpect(jsonPath("$.data.submittedAt").value("2026-11-22T00:00:00"));
        assertThat(votes.findAll()).singleElement().satisfies(v -> assertThat(v.getVoterId()).isEqualTo(member.getId()));
    }

    @DisplayName("마감 직전은 허용하고 시작 직전·마감 시각·마감 이후는 거절한다")
    @ParameterizedTest
    @ValueSource(strings = {"before-start", "before-end", "at-end", "after-end"})
    void validatesTimeBoundary(String point) throws Exception {
        // given
        createMember(MemberRole.OB);
        Instant now = switch (point) {
            case "before-start" -> START.minusSeconds(1);
            case "before-end" -> END.minusSeconds(1);
            case "at-end" -> END;
            default -> END.plusSeconds(1);
        };
        when(clock.instant()).thenReturn(now);
        // when
        var result = submit(body(project.getId()));
        // then
        if (point.equals("before-end")) {
            result.andExpect(status().isCreated());
            assertThat(votes.count()).isEqualTo(1);
        } else {
            result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PROJECT_403_1"));
            assertThat(votes.count()).isZero();
        }
    }

    @DisplayName("재제출은 선택을 바꾸지 않으며 마감 이후에도 409를 반환한다")
    @Test
    void preservesOriginalVote() throws Exception {
        // given
        createMember(MemberRole.OB);
        submit(body(project.getId())).andExpect(status().isCreated());
        var other = projects.saveAndFlush(Project.create("다른 작품", "요약", "설명", 1));
        when(clock.instant()).thenReturn(END);
        // when
        var result = submit(body(other.getId()));
        // then
        result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROJECT_409_1"));
        assertThat(votes.findAll()).singleElement().satisfies(v -> assertThat(v.getProjectId()).isEqualTo(project.getId()));
    }

    @DisplayName("다른 프로젝트를 동시 선택해도 한 건만 저장하고 나머지는 409로 응답한다")
    @Test
    void rejectsConcurrentVote() throws Exception {
        // given
        createMember(MemberRole.OB);
        var other = projects.saveAndFlush(Project.create("다른 작품", "요약", "설명", 1));
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> a = () -> { start.await(); return submit(body(project.getId())).andReturn().getResponse().getStatus(); };
            Callable<Integer> b = () -> { start.await(); return submit(body(other.getId())).andReturn().getResponse().getStatus(); };
            // when
            var first = pool.submit(a);
            var second = pool.submit(b);
            start.countDown();
            var statuses = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            // then
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
            assertThat(votes.count()).isEqualTo(1);
        }
    }

    @DisplayName("14기 역할은 프로젝트 투표에 참여할 수 없다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonOb(MemberRole role) throws Exception {
        // given
        createMember(role);
        // when
        var result = submit(body(project.getId()));
        // then
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_403"));
        assertThat(votes.count()).isZero();
    }

    @DisplayName("프로필 미생성 및 미인증 요청은 투표할 수 없다")
    @Test
    void requiresProfileAndAuthentication() throws Exception {
        // given
        String body = body(project.getId());
        // when
        var missingProfile = submit(body);
        var anonymous = mvc.perform(post(PATH).contentType("application/json").content(body));
        // then
        missingProfile.andExpect(status().isForbidden());
        anonymous.andExpect(status().isUnauthorized());
        assertThat(votes.count()).isZero();
    }

    @DisplayName("존재하지 않는 프로젝트에는 투표를 저장하지 않는다")
    @Test
    void rejectsUnknownProject() throws Exception {
        // given
        createMember(MemberRole.OB);
        // when
        var result = submit(body(999999L));
        // then
        result.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROJECT_404_1"));
        assertThat(votes.count()).isZero();
    }

    @DisplayName("누락·음수·배열 형태의 프로젝트 선택을 거절한다")
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"projectId\":0}", "{\"projectId\":-1}", "{\"projectId\":[1,2]}"})
    void rejectsInvalidInput(String body) throws Exception {
        // given
        createMember(MemberRole.OB);
        // when
        var result = submit(body);
        // then
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_400_2"));
        assertThat(votes.count()).isZero();
    }

    private Member createMember(MemberRole role) {
        return members.saveAndFlush(Member.create(user, "투표자", role == MemberRole.OB ? null : 14,
                role, role == MemberRole.OB ? null : Part.BACKEND));
    }
    private String body(Long id) { return "{\"projectId\":" + id + "}"; }
    private ResultActions submit(String body) throws Exception {
        return mvc.perform(post(PATH).header("Authorization", "Bearer " + tokens.createAccessToken(user.getId()))
                .contentType("application/json").content(body));
    }
}
