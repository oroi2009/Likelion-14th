package org.hansung.likelion14th.project;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hansung.likelion14th.domain.member.entity.*;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.domain.project.entity.*;
import org.hansung.likelion14th.domain.project.repository.*;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:project-list;DB_CLOSE_DELAY=-1",
    "app.project.images.base-url=https://images.example.com/",
    "spring.jpa.properties.hibernate.generate_statistics=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProjectListIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired MemberRepository members;
    @Autowired ProjectRepository projects;
    @Autowired ProjectImageRepository images;
    @Autowired JwtTokenProvider tokens;
    @Autowired EntityManagerFactory emf;
    private User user;
    private String token;

    @BeforeEach
    void prepare() {
        images.deleteAll(); projects.deleteAll(); members.deleteAll(); users.deleteAll();
        user = users.saveAndFlush(User.create("project-reader"));
        token = tokens.createAccessToken(user.getId());
    }

    @DisplayName("OB는 노출 순서대로 요약과 첫 이미지를 조회하며 이미지 없는 프로젝트도 포함된다")
    @Test
    void listsCardsInOrder() throws Exception {
        // given
        createMember(MemberRole.OB);
        var second = projects.saveAndFlush(Project.create("두번째", "둘 요약", "둘 상세", 2));
        var first = projects.saveAndFlush(Project.create("첫번째", "첫 요약", "첫 상세", 1));
        images.saveAndFlush(ProjectImage.create(first, "projects/1/detail.png", null, 5));
        images.saveAndFlush(ProjectImage.create(first, "projects/1/cover.png", null, 2));

        // when
        var result = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token));

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].projectId").value(first.getId()))
                .andExpect(jsonPath("$.data[0].name").value("첫번째"))
                .andExpect(jsonPath("$.data[0].tagline").value("첫 요약"))
                .andExpect(jsonPath("$.data[0].thumbnailUrl").value("https://images.example.com/projects/1/cover.png"))
                .andExpect(jsonPath("$.data[0].length()").value(4))
                .andExpect(jsonPath("$.data[1].projectId").value(second.getId()))
                .andExpect(jsonPath("$.data[1].thumbnailUrl").value(nullValue()));
    }

    @DisplayName("프로젝트가 늘어도 목록 조회 SQL 수는 증가하지 않는다")
    @Test
    void avoidsPerProjectImageQueries() throws Exception {
        // given
        createMember(MemberRole.OB);
        var first = projects.saveAndFlush(Project.create("작품1", "요약", "상세", 1));
        images.saveAndFlush(ProjectImage.create(first, "projects/1/cover.png", null, 0));
        var stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        long baseline = stats.getPrepareStatementCount();
        for (int i = 2; i <= 6; i++) {
            var project = projects.saveAndFlush(Project.create("작품" + i, "요약", "상세", i));
            images.saveAndFlush(ProjectImage.create(project, "projects/" + i + "/cover.png", null, 0));
        }
        stats.clear();

        // when
        var result = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token));
        long expanded = stats.getPrepareStatementCount();

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(6));
        assertThat(expanded).isEqualTo(baseline).isLessThanOrEqualTo(3);
    }

    @DisplayName("프로젝트가 없으면 빈 목록을 반환한다")
    @Test
    void returnsEmptyList() throws Exception {
        // given
        createMember(MemberRole.OB);
        // when
        var result = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token));
        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
    }

    @DisplayName("OB 외 역할은 프로젝트 목록을 조회할 수 없다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonOb(MemberRole role) throws Exception {
        // given
        createMember(role);
        // when
        var result = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token));
        // then
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_403"));
    }

    @DisplayName("프로필 미생성과 미인증 요청은 프로젝트 목록을 조회할 수 없다")
    @Test
    void requiresObProfile() throws Exception {
        // given
        var authenticated = get("/api/projects").header("Authorization", "Bearer " + token);
        // when
        var missingProfile = mvc.perform(authenticated);
        var anonymous = mvc.perform(get("/api/projects"));
        // then
        missingProfile.andExpect(status().isForbidden());
        anonymous.andExpect(status().isUnauthorized());
    }

    private void createMember(MemberRole role) {
        members.saveAndFlush(Member.create(user, "동료", role == MemberRole.OB ? null : 14,
                role, role == MemberRole.OB ? null : Part.BACKEND));
    }
}
