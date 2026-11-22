package org.hansung.likelion14th.rollingpaper;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:rolling-recipients;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RollingRecipientIntegrationTests {
    private static final String PATH = "/api/rolling-papers/recipients";
    @Autowired MockMvc mvc;
    @Autowired MemberRepository members;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    private User user;
    private String token;
    private int sequence;

    @BeforeEach
    void prepare() {
        members.deleteAll(); users.deleteAll();
        user = users.saveAndFlush(User.create("searcher"));
        token = tokens.createAccessToken(user.getId());
        sequence = 0;
    }

    @DisplayName("14기 모든 역할은 본인·OB·미가입 프로필을 제외한 대상을 조회한다")
    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = "OB", mode = EnumSource.Mode.EXCLUDE)
    void eligibleRolesSearch(MemberRole role) throws Exception {
        // given
        createMe(role);
        var recipient = createRecipient("동료", MemberRole.MEMBER, Part.DESIGN);
        createRecipient("OB", MemberRole.OB, null);
        users.saveAndFlush(User.create("no-profile"));

        // when
        var result = mvc.perform(request());

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].memberId").value(recipient.getId()))
                .andExpect(jsonPath("$.data[0].name").value("동료"))
                .andExpect(jsonPath("$.data[0].part").value("DESIGN"))
                .andExpect(jsonPath("$.data[0].length()").value(3));
    }

    @DisplayName("파트와 이름 부분 검색을 함께 적용하고 이름이 같으면 ID순으로 반환한다")
    @Test
    void combinesFiltersAndPreservesNamesakes() throws Exception {
        // given
        createMe(MemberRole.MEMBER);
        var first = createRecipient("김동료", MemberRole.STAFF, Part.BACKEND);
        var second = createRecipient("김동료", MemberRole.LEAD, Part.BACKEND);
        createRecipient("김다른파트", MemberRole.MEMBER, Part.DESIGN);
        createRecipient("이다른이름", MemberRole.MEMBER, Part.BACKEND);

        // when
        var result = mvc.perform(request().param("keyword", "  김  ").param("part", "BACKEND"));

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].memberId").value(first.getId()))
                .andExpect(jsonPath("$.data[1].memberId").value(second.getId()));
    }

    @DisplayName("검색어가 공백이면 전체 14기 대상을 이름순으로 조회한다")
    @Test
    void blankKeywordListsAllSorted() throws Exception {
        // given
        createMe(MemberRole.MEMBER);
        createRecipient("하늘", MemberRole.REP, Part.PLAN);
        createRecipient("가람", MemberRole.VICE_REP, Part.FRONTEND);

        // when
        var result = mvc.perform(request().param("keyword", "  "));

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data[0].name").value("가람"))
                .andExpect(jsonPath("$.data[1].name").value("하늘"));
    }

    @DisplayName("LIKE 특수문자는 검색 범위를 확장하지 않고 문자 그대로 검색한다")
    @ParameterizedTest
    @ValueSource(strings = {"%", "_", "!"})
    void escapesWildcards(String keyword) throws Exception {
        // given
        createMe(MemberRole.MEMBER);
        createRecipient("대상" + keyword, MemberRole.MEMBER, Part.PLAN);
        createRecipient("일반이름", MemberRole.MEMBER, Part.PLAN);

        // when
        var result = mvc.perform(request().param("keyword", keyword));

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("대상" + keyword));
    }

    @DisplayName("검색 결과가 없으면 200과 빈 목록을 반환한다")
    @Test
    void returnsEmptyList() throws Exception {
        // given
        createMe(MemberRole.MEMBER);

        // when
        var result = mvc.perform(request().param("keyword", "없음"));

        // then
        result.andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
    }

    @DisplayName("OB와 프로필 미생성 사용자의 검색을 거절한다")
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsIneligibleSearcher(boolean ob) throws Exception {
        // given
        if (ob) createMe(MemberRole.OB);

        // when
        var result = mvc.perform(request());

        // then
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_403"));
    }

    @DisplayName("미인증 사용자의 검색을 거절한다")
    @Test
    void requiresAuthentication() throws Exception {
        // given
        var request = get(PATH);

        // when
        var result = mvc.perform(request);

        // then
        result.andExpect(status().isUnauthorized());
    }

    @DisplayName("잘못된 파트나 50자를 초과하는 검색어를 거절한다")
    @ParameterizedTest
    @ValueSource(strings = {"part", "keyword"})
    void validatesQuery(String field) throws Exception {
        // given
        createMe(MemberRole.MEMBER);
        var request = request().param(field, field.equals("part") ? "UNKNOWN" : "가".repeat(51));

        // when
        var result = mvc.perform(request);

        // then
        result.andExpect(status().isBadRequest());
    }

    private void createMe(MemberRole role) {
        members.saveAndFlush(Member.create(user, "본인", role == MemberRole.OB ? null : 14,
                role, role == MemberRole.OB ? null : Part.BACKEND));
    }
    private Member createRecipient(String name, MemberRole role, Part part) {
        var account = users.saveAndFlush(User.create("recipient-" + ++sequence));
        return members.saveAndFlush(Member.create(account, name, role == MemberRole.OB ? null : 14, role, part));
    }
    private MockHttpServletRequestBuilder request() {
        return get(PATH).header("Authorization", "Bearer " + token);
    }
}
