package org.hansung.likelion14th.domain.attendance.entity;

import org.hansung.likelion14th.domain.member.entity.MemberRole;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.hansung.likelion14th.domain.common.DomainChecks;
import org.hansung.likelion14th.domain.event.entity.Event;
import org.hansung.likelion14th.domain.member.entity.EventMember;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "ob_responses", uniqueConstraints = {
    @UniqueConstraint(name = "uk_ob_member", columnNames = {"member_id"})
}, check = @CheckConstraint(constraint = "cohort > 0 and ((attendance = 'ABSENT' and is_late = false and expected_arrival_at is null) or (attendance = 'ATTEND' and ((is_late = false and expected_arrival_at is null) or (is_late = true and expected_arrival_at is not null))))"))
public class ObResponse extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false, updatable = false)
    private Event event;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(name = "event_id", referencedColumnName = "event_id", insertable = false, updatable = false),
        @JoinColumn(name = "member_id", referencedColumnName = "id", insertable = false, updatable = false)
    })
    private EventMember member;

    @Column(name = "name", nullable = false, length = 50)
    private String name;

    @Column(name = "cohort", nullable = false)
    private int cohort;

    @Enumerated(EnumType.STRING)
    @Column(name = "attendance", nullable = false, length = 16)
    private Attendance attendance;

    @org.hibernate.annotations.ColumnDefault("false")
    @Column(name = "is_late", nullable = false)
    private boolean late;

    @Column(name = "expected_arrival_at", nullable = true)
    private LocalDateTime expectedArrivalAt;

    @Column(name = "submitted_at", nullable = false)
    private LocalDateTime submittedAt;

    public static ObResponse create(EventMember member, String name, int cohort, Attendance attendance,
                                    boolean late, LocalDateTime expectedArrivalAt, LocalDateTime submittedAt) {
        if (member.getRole() != MemberRole.OB)
            throw new IllegalArgumentException("OB만 참석 응답을 제출할 수 있습니다.");
        Objects.requireNonNull(attendance);
        if (cohort <= 0 || (attendance == Attendance.ABSENT && late)
                || (late != (expectedArrivalAt != null)))
            throw new IllegalArgumentException("참석 여부와 도착 정보가 일치하지 않습니다.");
        ObResponse response = new ObResponse();
        response.event = member.getEvent();
        response.memberId = DomainChecks.persisted(member.getId());
        response.member = member;
        response.name = DomainChecks.text(name, 50, "name");
        response.cohort = cohort;
        response.attendance = attendance;
        response.late = late;
        response.expectedArrivalAt = expectedArrivalAt;
        response.submittedAt = Objects.requireNonNull(submittedAt);
        return response;
    }
}
