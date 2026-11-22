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

    @DisplayName("OB는 상세 소개 전체와 해당 프로젝트의 이미지만 노출 순서대로 조회한다")
    @Test
    void readsProjectDetails() throws Exception {
        // given
        createMember(MemberRole.OB);
        var project = projects.saveAndFlush(Project.create("작품", "대표 요약", "전체 상세 설명", 1));
        var other = projects.saveAndFlush(Project.create("다른 작품", "다른 요약", "다른 설명", 2));
        var last = images.saveAndFlush(ProjectImage.create(project, "projects/1/last.png", null, 8));
        var first = images.saveAndFlush(ProjectImage.create(project, "projects/1/first.png", "첫 화면", 2));
        images.saveAndFlush(ProjectImage.create(other, "projects/2/cover.png", null, 0));
        var stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.clear();

        // when
        var result = mvc.perform(get("/api/projects/" + project.getId()).header("Authorization", "Bearer " + token));
        long queryCount = stats.getPrepareStatementCount();

        // then
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.projectId").value(project.getId()))
                .andExpect(jsonPath("$.data.name").value("작품"))
                .andExpect(jsonPath("$.data.tagline").value("대표 요약"))
                .andExpect(jsonPath("$.data.description").value("전체 상세 설명"))
                .andExpect(jsonPath("$.data.images.length()").value(2))
                .andExpect(jsonPath("$.data.images[0].imageId").value(first.getId()))
                .andExpect(jsonPath("$.data.images[0].imageUrl").value("https://images.example.com/projects/1/first.png"))
                .andExpect(jsonPath("$.data.images[0].altText").value("첫 화면"))
                .andExpect(jsonPath("$.data.images[0].sortOrder").value(2))
                .andExpect(jsonPath("$.data.images[1].imageId").value(last.getId()))
                .andExpect(jsonPath("$.data.images[1].altText").value(nullValue()));
        assertThat(queryCount).isLessThanOrEqualTo(4);
    }

    @DisplayName("이미지가 없는 프로젝트 상세는 빈 이미지 목록을 반환한다")
    @Test
    void readsDetailWithoutImages() throws Exception {
        // given
        createMember(MemberRole.OB);
        var project = projects.saveAndFlush(Project.create("작품", "요약", "설명", 0));
        // when
        var result = mvc.perform(get("/api/projects/" + project.getId()).header("Authorization", "Bearer " + token));
        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data.images").isEmpty());
    }

    @DisplayName("없는 프로젝트 상세는 도메인 404 오류를 반환한다")
    @Test
    void rejectsMissingProject() throws Exception {
        // given
        createMember(MemberRole.OB);
        // when
        var result = mvc.perform(get("/api/projects/999999").header("Authorization", "Bearer " + token));
        // then
        result.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROJECT_404_1"));
    }

    @DisplayName("프로젝트 ID가 양수가 아니거나 숫자가 아니면 400으로 거절한다")
    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "invalid"})
    void validatesDetailId(String id) throws Exception {
        // given
        createMember(MemberRole.OB);
        // when
        var result = mvc.perform(get("/api/projects/" + id).header("Authorization", "Bearer " + token));
        // then
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_400_3"));
    }

    @DisplayName("OB 외 역할은 프로젝트 존재 여부와 관계없이 상세 조회가 거절된다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonObDetail(MemberRole role) throws Exception {
        // given
        createMember(role);
        // when
        var result = mvc.perform(get("/api/projects/999999").header("Authorization", "Bearer " + token));
        // then
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_403"));
    }

    @DisplayName("미인증 또는 프로필 미생성 사용자는 상세 조회를 할 수 없다")
    @Test
    void requiresProfileForDetail() throws Exception {
        // given
        var request = get("/api/projects/999999").header("Authorization", "Bearer " + token);
        // when
        var missingProfile = mvc.perform(request);
        var anonymous = mvc.perform(get("/api/projects/999999"));
        // then
        missingProfile.andExpect(status().isForbidden());
        anonymous.andExpect(status().isUnauthorized());
    }

    private void createMember(MemberRole role) {
        members.saveAndFlush(Member.create(user, "동료", role == MemberRole.OB ? null : 14,
                role, role == MemberRole.OB ? null : Part.BACKEND));
    }
}
