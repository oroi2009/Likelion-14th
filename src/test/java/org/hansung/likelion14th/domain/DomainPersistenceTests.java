package org.hansung.likelion14th.domain;

import jakarta.persistence.EntityManager;
import org.hansung.likelion14th.domain.attendance.entity.*;
import org.hansung.likelion14th.domain.award.entity.*;
import org.hansung.likelion14th.domain.event.entity.Event;
import org.hansung.likelion14th.domain.member.entity.*;
import org.hansung.likelion14th.domain.project.entity.*;
import org.hansung.likelion14th.domain.rollingpaper.entity.RollingMessage;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.LocalDateTime;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.hbm2ddl.halt_on_error=true")
@ActiveProfiles("test")
class DomainPersistenceTests {
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 18, 0);

    // 환경 변수가 있으면 새 MySQL 테스트 DB를 사용한다. 기존 테이블이 있으면 생성을 실패시킨다.
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("ENTITY_TEST_DB_URL");
        if (url != null) {
            registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
            registry.add("spring.jpa.properties.jakarta.persistence.schema-generation.database.action", () -> "create");
            registry.add("spring.datasource.url", () -> url);
            registry.add("spring.datasource.username", () -> System.getenv("ENTITY_TEST_DB_USERNAME"));
            registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("ENTITY_TEST_DB_PASSWORD", ""));
            registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        }
    }
    private void tx(Runnable action) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> action.run());
    }
    private <T> T save(T value) { em.persist(value); em.flush(); return value; }
    private Event event() {
        return save(Event.create("멋사의 밤", NOW, "한성대", 15000, null,
                NOW.minusHours(1), NOW.plusHours(1), NOW, NOW.plusDays(1),
                NOW.minusDays(7), NOW.minusDays(1), NOW, NOW.plusHours(1)));
    }
    private EventMember member(Event event, MemberRole role) {
        return save(EventMember.create(event, save(User.create(UUID.randomUUID().toString())), "동료",
                role == MemberRole.OB ? null : 14, role, role == MemberRole.OB ? null : Part.BACKEND));
    }
    private AwardCategory category(Event event, int order) {
        return save(AwardCategory.create(event, "부문 " + order, "설명", order));
    }

    // 모든 엔티티가 감사 필드를 상속하고 저장 시 한국 시간으로 기록된다
    @Test
    @DisplayName("모든 엔티티가 감사 필드를 상속하고 저장 시 한국 시간으로 기록된다")
    void allEntitiesInheritAuditing() {
        tx(() -> {
            // given
            User user = User.create(UUID.randomUUID().toString());

            // when
            save(user);

            // then
            assertThat(em.getMetamodel().getEntities()).allSatisfy(type ->
                    assertThat(BaseEntity.class.isAssignableFrom(type.getJavaType())).isTrue());
            assertThat(user.getCreatedAt()).isCloseTo(LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")),
                    org.assertj.core.api.Assertions.within(5, java.time.temporal.ChronoUnit.SECONDS));
            assertThat(user.getUpdatedAt()).isNotNull();
        });
    }

    // 같은 행사와 계정으로 프로필을 중복 저장할 수 없다
    @Test
    @DisplayName("같은 행사와 계정으로 프로필을 중복 저장할 수 없다")
    void profileIsUniquePerEventAndUser() {
        tx(() -> {
            // given
            Event event = event();
            User user = save(User.create(UUID.randomUUID().toString()));
            save(EventMember.create(event, user, "동료", 14, MemberRole.MEMBER, Part.BACKEND));

            // when
            var error1 = catchThrowable(() -> jdbc.update(
                    "insert into event_members (event_id, user_id, display_name, cohort, role, part) values (?, ?, ?, ?, ?, ?)",
                    event.getId(), user.getId(), "동료", 14, "MEMBER", "BACKEND"));

            // then
            assertThat(error1)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 같은 계정도 행사가 다르면 각각 프로필을 가질 수 있다
    @Test
    @DisplayName("같은 계정도 행사가 다르면 각각 프로필을 가질 수 있다")
    void sameAccountCanHaveProfilesInDifferentEvents() {
        tx(() -> {
            // given
            User user = save(User.create(UUID.randomUUID().toString()));

            // when
            EventMember first = save(EventMember.create(event(), user, "동료", 14, MemberRole.MEMBER, Part.BACKEND));
            EventMember second = save(EventMember.create(event(), user, "동료", null, MemberRole.OB, null));

            // then
            assertThat(first.getId()).isNotEqualTo(second.getId());
            assertThat(jdbc.queryForObject("select role from event_members where id = ?", String.class, first.getId()))
                    .isEqualTo("MEMBER");
            assertThat(jdbc.queryForObject("select part from event_members where id = ?", String.class, first.getId()))
                    .isEqualTo("BACKEND");
        });
    }

    // 계정 없는 후보에게 투표하고 답변의 후보·부문·행사를 다시 조회한다
    @Test
    @DisplayName("계정 없는 후보에게 투표하고 답변의 후보·부문·행사를 다시 조회한다")
    void candidateDoesNotNeedAccountAndAnswersReloadRelations() {
        tx(() -> {
            // given
            Event event = event();
            AwardCandidate candidate = save(AwardCandidate.create(event, "천성진", Part.BACKEND));
            Ballot ballot = save(Ballot.create(member(event, MemberRole.MEMBER), NOW));
            AwardCategory category = category(event, 0);

            // when
            BallotAnswer answer = save(BallotAnswer.create(ballot, category, candidate));
            em.clear();
            BallotAnswer loaded = em.find(BallotAnswer.class, answer.getId());

            // then
            assertThat(loaded.getCandidate().getName()).isEqualTo("천성진");
            assertThat(loaded.getCategory().getTitle()).isEqualTo("부문 0");
            assertThat(loaded.getBallot().getEvent().getId()).isEqualTo(event.getId());
        });
    }

    // 직접 SQL을 실행해도 다른 행사의 후보에게 투표할 수 없다
    @Test
    @DisplayName("직접 SQL을 실행해도 다른 행사의 후보에게 투표할 수 없다")
    void databaseRejectsCrossEventCandidateEvenWhenFactoryIsBypassed() {
        tx(() -> {
            // given
            Event first = event();
            Event second = event();
            Ballot ballot = save(Ballot.create(member(first, MemberRole.MEMBER), NOW));
            AwardCategory category = category(first, 0);
            AwardCandidate candidate = save(AwardCandidate.create(second, "다른 행사", Part.BACKEND));

            // when
            var error2 = catchThrowable(() -> jdbc.update(
                    "insert into ballot_answers (event_id, ballot_id, category_id, candidate_id) values (?, ?, ?, ?)",
                    first.getId(), ballot.getId(), category.getId(), candidate.getId()));

            // then
            assertThat(error2)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 투표지와 다른 행사의 시상 부문을 연결할 수 없다
    @Test
    @DisplayName("투표지와 다른 행사의 시상 부문을 연결할 수 없다")
    void databaseRejectsCrossEventCategoryAndBallot() {
        tx(() -> {
            // given
            Event first = event();
            Event second = event();
            Ballot ballot = save(Ballot.create(member(first, MemberRole.MEMBER), NOW));
            AwardCandidate candidate = save(AwardCandidate.create(first, "동료", Part.BACKEND));
            AwardCategory otherCategory = category(second, 0);

            // when
            var error3 = catchThrowable(() -> jdbc.update(
                    "insert into ballot_answers (event_id, ballot_id, category_id, candidate_id) values (?, ?, ?, ?)",
                    first.getId(), ballot.getId(), otherCategory.getId(), candidate.getId()));

            // then
            assertThat(error3)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 한 투표지에서 같은 부문에 답변을 중복 저장할 수 없다
    @Test
    @DisplayName("한 투표지에서 같은 부문에 답변을 중복 저장할 수 없다")
    void answerCategoryCannotBeRepeatedWithinBallot() {
        tx(() -> {
            // given
            Event event = event();
            Ballot ballot = save(Ballot.create(member(event, MemberRole.MEMBER), NOW));
            AwardCategory category = category(event, 0);
            AwardCandidate candidate = save(AwardCandidate.create(event, "동료", Part.BACKEND));
            save(BallotAnswer.create(ballot, category, candidate));

            // when
            var error4 = catchThrowable(() -> jdbc.update(
                    "insert into ballot_answers (event_id, ballot_id, category_id, candidate_id) values (?, ?, ?, ?)",
                    event.getId(), ballot.getId(), category.getId(), candidate.getId()));

            // then
            assertThat(error4)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 다른 행사의 회원에게 롤링페이퍼를 저장할 수 없다
    @Test
    @DisplayName("다른 행사의 회원에게 롤링페이퍼를 저장할 수 없다")
    void databaseRejectsCrossEventMessageRecipient() {
        tx(() -> {
            // given
            Event event = event();
            EventMember sender = member(event, MemberRole.MEMBER);
            EventMember recipient = member(event(), MemberRole.MEMBER);

            // when
            var error5 = catchThrowable(() -> jdbc.update(
                    "insert into rolling_messages (event_id, sender_member_id, recipient_member_id, body, is_anonymous, request_id) values (?, ?, ?, ?, ?, ?)",
                    event.getId(), sender.getId(), recipient.getId(), "고마워", true, UUID.randomUUID().toString()));

            // then
            assertThat(error5)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 미저장 수신자·공백 본문·300자 초과 본문은 메시지 생성 시 거절한다
    @Test
    @DisplayName("미저장 수신자·공백 본문·300자 초과 본문은 메시지 생성 시 거절한다")
    void messageRequiresPersistedProfileAndValidBody() {
        tx(() -> {
            // given
            Event event = event();
            EventMember sender = member(event, MemberRole.MEMBER);
            EventMember unsaved = EventMember.create(event, save(User.create(UUID.randomUUID().toString())),
                    "미완료", 14, MemberRole.MEMBER, Part.PLAN);

            // when
            var error6 = catchThrowable(() -> RollingMessage.create(sender, unsaved, "고마워", UUID.randomUUID()));

            // then
            assertThat(error6)
                    .isInstanceOf(IllegalArgumentException.class);

            // when
            var error7 = catchThrowable(() -> RollingMessage.create(sender, sender, "  ", UUID.randomUUID()));

            // then
            assertThat(error7)
                    .isInstanceOf(IllegalArgumentException.class);

            // when
            var error8 = catchThrowable(() -> RollingMessage.create(sender, sender, "가".repeat(301), UUID.randomUUID()));

            // then
            assertThat(error8)
                    .isInstanceOf(IllegalArgumentException.class);
        });
    }

    // 메시지의 수신자·익명 여부·요청 ID를 보존하고 중복 요청 ID를 차단한다
    @Test
    @DisplayName("메시지의 수신자·익명 여부·요청 ID를 보존하고 중복 요청 ID를 차단한다")
    void messageRequestIsUniqueAndRelationsReload() {
        tx(() -> {
            // given
            Event event = event();
            EventMember sender = member(event, MemberRole.MEMBER);
            EventMember recipient = member(event, MemberRole.MEMBER);
            UUID request = UUID.randomUUID();

            // when
            RollingMessage message = save(RollingMessage.create(sender, recipient, "고마워", request));
            em.clear();
            RollingMessage loaded = em.find(RollingMessage.class, message.getId());

            // then
            assertThat(loaded.getRequestId()).isEqualTo(request);
            assertThat(loaded.getRecipient().getId()).isEqualTo(recipient.getId());
            assertThat(loaded.isAnonymous()).isTrue();

            // when
            var error9 = catchThrowable(() -> jdbc.update(
                    "insert into rolling_messages (event_id, sender_member_id, recipient_member_id, body, is_anonymous, request_id) values (?, ?, ?, ?, ?, ?)",
                    event.getId(), sender.getId(), recipient.getId(), "고마워", true, request.toString()));

            // then
            assertThat(error9)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 참석 응답의 이름·기수를 보존하고 잘못된 늦참 정보와 중복 제출을 차단한다
    @Test
    @DisplayName("참석 응답의 이름·기수를 보존하고 잘못된 늦참 정보와 중복 제출을 차단한다")
    void attendancePreservesSnapshotAndValidatesConditionalFields() {
        tx(() -> {
            // given
            EventMember ob = member(event(), MemberRole.OB);

            // when
            ObResponse response = save(ObResponse.create(ob, "제출 당시 이름", 12, Attendance.ABSENT, false, null, NOW));

            // then
            assertThat(response.getName()).isEqualTo("제출 당시 이름");
            assertThat(response.getCohort()).isEqualTo(12);
            assertThat(jdbc.queryForObject("select attendance from ob_responses where id = ?", String.class, response.getId()))
                    .isEqualTo("ABSENT");

            // when
            var error10 = catchThrowable(() -> ObResponse.create(ob, "동료", 12, Attendance.ABSENT, true, NOW, NOW));

            // then
            assertThat(error10)
                    .isInstanceOf(IllegalArgumentException.class);

            // when
            var error11 = catchThrowable(() -> ObResponse.create(ob, "동료", 12, Attendance.ATTEND, true, null, NOW));

            // then
            assertThat(error11)
                    .isInstanceOf(IllegalArgumentException.class);

            // when
            var error12 = catchThrowable(() -> jdbc.update(
                    "insert into ob_responses (event_id, member_id, name, cohort, attendance, is_late, submitted_at) values (?, ?, ?, ?, ?, ?, ?)",
                    ob.getEvent().getId(), ob.getId(), "중복", 12, "ABSENT", false, NOW));

            // then
            assertThat(error12)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 파트가 없는 현역 회원과 존재하지 않는 계정의 프로필 저장을 차단한다
    @Test
    @DisplayName("파트가 없는 현역 회원과 존재하지 않는 계정의 프로필 저장을 차단한다")
    void databaseRejectsInvalidProfileAndMissingForeignKeys() {
        tx(() -> {
            // given
            Event event = event();
            User user = save(User.create(UUID.randomUUID().toString()));

            // when
            var error13 = catchThrowable(() -> jdbc.update(
                    "insert into event_members (event_id, user_id, display_name, cohort, role, part) values (?, ?, ?, ?, ?, ?)",
                    event.getId(), user.getId(), "동료", 14, "MEMBER", null));

            // then
            assertThat(error13)
                    .satisfies(DomainPersistenceTests::assertCheckViolation);

            // when
            var error14 = catchThrowable(() -> jdbc.update(
                    "insert into event_members (event_id, user_id, display_name, cohort, role, part) values (?, ?, ?, ?, ?, ?)",
                    event.getId(), Long.MAX_VALUE, "동료", 14, "MEMBER", "BACKEND"));

            // then
            assertThat(error14)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 메시지 수신자로 참조된 행사 회원을 삭제할 수 없다
    @Test
    @DisplayName("메시지 수신자로 참조된 행사 회원을 삭제할 수 없다")
    void databaseRejectsDeletionOfReferencedMember() {
        tx(() -> {
            // given
            Event event = event();
            EventMember sender = member(event, MemberRole.MEMBER);
            EventMember recipient = member(event, MemberRole.MEMBER);
            save(RollingMessage.create(sender, recipient, "고마워", UUID.randomUUID()));

            // when
            var error15 = catchThrowable(() -> jdbc.update("delete from event_members where id = ?", recipient.getId()));

            // then
            assertThat(error15)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 이미지의 프로젝트 관계를 조회하고 같은 프로젝트의 이미지 순서 중복을 차단한다
    @Test
    @DisplayName("이미지의 프로젝트 관계를 조회하고 같은 프로젝트의 이미지 순서 중복을 차단한다")
    void projectImageOrderIsUniqueAndImageLoadsProject() {
        tx(() -> {
            // given
            Project project = save(Project.create(event(), "작품", "소개", "설명", 0));

            // when
            ProjectImage image = save(ProjectImage.create(project, "https://example.com/image.png", "소개 이미지", 0));
            em.clear();

            // then
            assertThat(em.find(ProjectImage.class, image.getId()).getProject().getName()).isEqualTo("작품");

            // when
            var error16 = catchThrowable(() -> jdbc.update(
                    "insert into project_images (project_id, image_url, sort_order) values (?, ?, ?)",
                    project.getId(), "https://example.com/other.png", 0));

            // then
            assertThat(error16)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 투표지에서 투표자를 조회하고 같은 회원의 중복 투표지를 차단한다
    @Test
    @DisplayName("투표지에서 투표자를 조회하고 같은 회원의 중복 투표지를 차단한다")
    void ballotIsUniquePerMemberAndCanReloadVoter() {
        tx(() -> {
            // given
            Event event = event();
            EventMember voter = member(event, MemberRole.MEMBER);

            // when
            Ballot ballot = save(Ballot.create(voter, NOW));
            em.clear();

            // then
            assertThat(em.find(Ballot.class, ballot.getId()).getVoter().getId()).isEqualTo(voter.getId());

            // when
            var error17 = catchThrowable(() -> jdbc.update(
                    "insert into ballots (event_id, voter_member_id, submitted_at) values (?, ?, ?)",
                    event.getId(), voter.getId(), NOW));

            // then
            assertThat(error17)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 다른 행사의 회원을 투표자로 연결할 수 없다
    @Test
    @DisplayName("다른 행사의 회원을 투표자로 연결할 수 없다")
    void databaseRejectsCrossEventVoter() {
        tx(() -> {
            // given
            Event first = event();
            EventMember otherVoter = member(event(), MemberRole.MEMBER);

            // when
            var error18 = catchThrowable(() -> jdbc.update(
                    "insert into ballots (event_id, voter_member_id, submitted_at) values (?, ?, ?)",
                    first.getId(), otherVoter.getId(), NOW));

            // then
            assertThat(error18)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 프로젝트 투표의 투표자·작품을 조회하고 회원의 중복 투표를 차단한다
    @Test
    @DisplayName("프로젝트 투표의 투표자·작품을 조회하고 회원의 중복 투표를 차단한다")
    void projectVoteIsUniqueAndBothRelationsReload() {
        tx(() -> {
            // given
            Event event = event();
            EventMember voter = member(event, MemberRole.OB);
            Project project = save(Project.create(event, "작품", "소개", "설명", 0));

            // when
            ProjectVote vote = save(ProjectVote.create(voter, project, NOW));
            em.clear();
            ProjectVote loaded = em.find(ProjectVote.class, vote.getId());

            // then
            assertThat(loaded.getVoter().getId()).isEqualTo(voter.getId());
            assertThat(loaded.getProject().getId()).isEqualTo(project.getId());

            // when
            var error19 = catchThrowable(() -> jdbc.update(
                    "insert into project_votes (event_id, voter_member_id, project_id, submitted_at) values (?, ?, ?, ?)",
                    event.getId(), voter.getId(), project.getId(), NOW));

            // then
            assertThat(error19)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    // 다른 행사의 프로젝트에 투표할 수 없다
    @Test
    @DisplayName("다른 행사의 프로젝트에 투표할 수 없다")
    void databaseRejectsCrossEventProject() {
        tx(() -> {
            // given
            Event event = event();
            EventMember voter = member(event, MemberRole.OB);
            Project other = save(Project.create(event(), "다른 작품", "소개", "설명", 0));

            // when
            var error20 = catchThrowable(() -> jdbc.update(
                    "insert into project_votes (event_id, voter_member_id, project_id, submitted_at) values (?, ?, ?, ?)",
                    event.getId(), voter.getId(), other.getId(), NOW));

            // then
            assertThat(error20)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }

    private static void assertCheckViolation(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null) root = root.getCause();
        assertThat(root).isInstanceOf(java.sql.SQLException.class);
        // CHECK 제약 위반 코드만 허용한다(MySQL: 3819, H2: 23513). 다른 SQL 오류는 통과시키지 않는다.
        assertThat(((java.sql.SQLException) root).getErrorCode()).isIn(3819, 23513);
    }

    // DB에서 비익명 메시지와 공백 본문을 거절한다
    @Test
    @DisplayName("DB에서 비익명 메시지와 공백 본문을 거절한다")
    void databaseEnforcesAnonymousMessageAndNonBlankBody() {
        tx(() -> {
            // given
            Event event = event();
            EventMember sender = member(event, MemberRole.MEMBER);
            EventMember recipient = member(event, MemberRole.MEMBER);

            // when
            var error21 = catchThrowable(() -> jdbc.update(
                    "insert into rolling_messages (event_id, sender_member_id, recipient_member_id, body, is_anonymous, request_id) values (?, ?, ?, ?, ?, ?)",
                    event.getId(), sender.getId(), recipient.getId(), "고마워", false, UUID.randomUUID().toString()));

            // then
            assertThat(error21)
                    .satisfies(DomainPersistenceTests::assertCheckViolation);

            // when
            var error22 = catchThrowable(() -> jdbc.update(
                    "insert into rolling_messages (event_id, sender_member_id, recipient_member_id, body, is_anonymous, request_id) values (?, ?, ?, ?, ?, ?)",
                    event.getId(), sender.getId(), recipient.getId(), "   ", true, UUID.randomUUID().toString()));

            // then
            assertThat(error22)
                    .satisfies(DomainPersistenceTests::assertCheckViolation);
        });
    }

    // DB에서 음수 참가비와 시작·종료가 같은 투표 기간을 거절한다
    @Test
    @DisplayName("DB에서 음수 참가비와 시작·종료가 같은 투표 기간을 거절한다")
    void databaseEnforcesEventPeriodAndNonNegativeFee() {
        tx(() -> {
            // given
            Event event = event();

            // when
            var error23 = catchThrowable(() -> jdbc.update("update events set fee_amount = -1 where id = ?", event.getId()));

            // then
            assertThat(error23)
                    .satisfies(DomainPersistenceTests::assertCheckViolation);

            // when
            var error24 = catchThrowable(() -> jdbc.update("update events set vote_closes_at = vote_opens_at where id = ?", event.getId()));

            // then
            assertThat(error24)
                    .satisfies(DomainPersistenceTests::assertCheckViolation);
        });
    }

    // DB에서 불참자의 늦참 표시와 다른 행사에 대한 참석 응답을 거절한다
    @Test
    @DisplayName("DB에서 불참자의 늦참 표시와 다른 행사에 대한 참석 응답을 거절한다")
    void databaseEnforcesAttendanceConditionsAndEventMembership() {
        tx(() -> {
            // given
            Event event = event();
            EventMember ob = member(event, MemberRole.OB);

            // when
            var error25 = catchThrowable(() -> jdbc.update(
                    "insert into ob_responses (event_id, member_id, name, cohort, attendance, is_late, submitted_at) values (?, ?, ?, ?, ?, ?, ?)",
                    event.getId(), ob.getId(), "동료", 12, "ABSENT", true, NOW));

            // then
            assertThat(error25)
                    .satisfies(DomainPersistenceTests::assertCheckViolation);

            // when
            var error26 = catchThrowable(() -> jdbc.update(
                    "insert into ob_responses (event_id, member_id, name, cohort, attendance, is_late, submitted_at) values (?, ?, ?, ?, ?, ?, ?)",
                    event().getId(), ob.getId(), "동료", 12, "ABSENT", false, NOW));

            // then
            assertThat(error26)
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        });
    }
}
