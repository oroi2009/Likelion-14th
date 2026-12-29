package org.hansung.likelion14th.project;

import jakarta.persistence.EntityManagerFactory;
import org.hansung.likelion14th.domain.member.entity.Member;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.entity.Part;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.project.entity.Project;
import org.hansung.likelion14th.domain.project.entity.ProjectImage;
import org.hansung.likelion14th.domain.project.repository.ProjectImageRepository;
import org.hansung.likelion14th.domain.project.repository.ProjectRepository;
import org.hansung.likelion14th.domain.project.service.ProjectService;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.cache.InMemoryCacheStore;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.hansung.likelion14th.global.security.LoginUser;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 프로젝트 조회 캐시를 켠 상태의 HTTP·트랜잭션 동작(ADR-0013 "구현 후 확인할 것"). */
class ProjectCacheIntegrationTests {
    abstract static class Base {
        @Autowired MockMvc mvc;
        @Autowired UserRepository users;
        @Autowired MemberRepository members;
        @Autowired ProjectRepository projects;
        @Autowired ProjectImageRepository images;
        @Autowired JwtTokenProvider tokens;
        String obToken;
        String memberToken;
        Project project;

        @BeforeEach
        void prepare() {
            images.deleteAll(); projects.deleteAll(); members.deleteAll(); users.deleteAll();
            obToken = tokens.createAccessToken(member("ob-reader", MemberRole.OB).getUser().getId());
            memberToken = tokens.createAccessToken(member("member-reader", MemberRole.MEMBER).getUser().getId());
            project = projects.saveAndFlush(Project.create("작품", "요약", "설명", 1));
            images.saveAndFlush(ProjectImage.create(project, "projects/1/cover.png", "첫 화면", 0));
        }

        Member member(String name, MemberRole role) {
            var user = users.saveAndFlush(User.create(name));
            return members.saveAndFlush(Member.create(user, "동료", role == MemberRole.OB ? null : 14,
                    role, role == MemberRole.OB ? null : Part.BACKEND));
        }

        String body(String path, String token) throws Exception {
            return mvc.perform(get(path).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        }
    }

    @TestConfiguration
    static class FakeRedis {
        @Bean
        @Primary
        InMemoryCacheStore inMemoryCacheStore() {
            return new InMemoryCacheStore();
        }
    }

    @Nested
    @SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:project-cache;DB_CLOSE_DELAY=-1",
        "app.project.images.base-url=https://images.example.com/",
        "app.cache.project.enabled=true",
        "spring.jpa.properties.hibernate.generate_statistics=true"})
    @AutoConfigureMockMvc
    @ActiveProfiles("test")
    @Import(FakeRedis.class)
    class Enabled extends Base {
        @Autowired InMemoryCacheStore store;
        @Autowired ProjectService service;
        @Autowired EntityManagerFactory emf;

        @BeforeEach
        void clearCache() {
            store.values.clear();
        }

        @DisplayName("캐시 미적중과 적중의 응답이 같다(목록·상세)")
        @Test
        void hitAndMissRespondTheSame() throws Exception {
            // when
            var listMiss = body("/api/projects", obToken);
            var listHit = body("/api/projects", obToken);
            var detailMiss = body("/api/projects/" + project.getId(), obToken);
            var detailHit = body("/api/projects/" + project.getId(), obToken);
            // then
            assertThat(listHit).isEqualTo(listMiss).contains("https://images.example.com/projects/1/cover.png");
            assertThat(detailHit).isEqualTo(detailMiss).contains("첫 화면");
            assertThat(store.values).containsKeys("likelion14:local:project:v1:list",
                    "likelion14:local:project:v1:detail:" + project.getId());
        }

        @DisplayName("적중하면 트랜잭션을 열지 않고 커넥션도 빌리지 않는다. 미적중일 때만 연다")
        @Test
        void hitOpensNoTransaction() {
            // given
            var stats = emf.unwrap(SessionFactory.class).getStatistics();
            var ob = new LoginUser(1L, 1L, MemberRole.OB);
            stats.clear();
            // when
            service.getProjects(ob);
            long missTransactions = stats.getTransactionCount();
            long missConnections = stats.getConnectCount();
            stats.clear();
            service.getProjects(ob);
            // then
            assertThat(missTransactions).isEqualTo(1);
            assertThat(missConnections).isEqualTo(1);
            assertThat(stats.getTransactionCount()).isZero();
            assertThat(stats.getConnectCount()).isZero();
            assertThat(stats.getPrepareStatementCount()).isZero();
        }

        @DisplayName("OB가 아니면 캐시가 차 있어도 목록·상세 모두 403이다")
        @Test
        void nonObForbiddenEvenWhenCached() throws Exception {
            // given
            body("/api/projects", obToken);
            body("/api/projects/" + project.getId(), obToken);
            // when
            var list = mvc.perform(get("/api/projects").header("Authorization", "Bearer " + memberToken));
            var detail = mvc.perform(get("/api/projects/" + project.getId()).header("Authorization", "Bearer " + memberToken));
            // then
            list.andExpect(status().isForbidden());
            detail.andExpect(status().isForbidden());
        }

        @DisplayName("없는 ID는 404이고 보관하지 않는다")
        @Test
        void missingIdNotCached() throws Exception {
            // when
            var result = mvc.perform(get("/api/projects/999999").header("Authorization", "Bearer " + obToken));
            // then
            result.andExpect(status().isNotFound());
            assertThat(store.values).doesNotContainKey("likelion14:local:project:v1:detail:999999");
        }
    }

    @Nested
    @SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:project-cache-redis-down;DB_CLOSE_DELAY=-1",
        "app.project.images.base-url=https://images.example.com/",
        "app.cache.project.enabled=true",
        // 아무것도 듣지 않는 포트: Redis 장애
        "spring.data.redis.port=1"})
    @AutoConfigureMockMvc
    @ActiveProfiles("test")
    class RedisDown extends Base {
        @DisplayName("redis 장애: DB로 읽어 목록·상세 조회가 성공한다")
        @Test
        void fallsBackToDb() throws Exception {
            // when
            var list = body("/api/projects", obToken);
            var detail = body("/api/projects/" + project.getId(), obToken);
            // then
            assertThat(list).contains("작품");
            assertThat(detail).contains("설명");
        }
    }
}
