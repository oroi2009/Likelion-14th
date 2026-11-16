package org.hansung.likelion14th.domain.member.entity;

import org.hansung.likelion14th.domain.user.entity.User;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.hansung.likelion14th.domain.common.DomainChecks;
import org.hansung.likelion14th.domain.event.entity.Event;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "event_members", uniqueConstraints = {
    @UniqueConstraint(name = "uk_member_event_user", columnNames = {"event_id", "user_id"}),
    @UniqueConstraint(name = "uk_member_event_id", columnNames = {"event_id", "id"})
}, check = @CheckConstraint(constraint = "(cohort is null or cohort > 0) and ((role = 'OB' and part is null) or (role <> 'OB' and cohort is not null and cohort = 14 and part is not null))"))
public class EventMember extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false, updatable = false)
    private Event event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @NotBlank
    @Size(max = 50)
    @Column(name = "display_name", nullable = false, length = 50)
    private String displayName;

    @Column(name = "cohort", nullable = true)
    private Integer cohort;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 16)
    private MemberRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "part", nullable = true, length = 16)
    private Part part;

    public static EventMember create(Event event, User user,
                                     String displayName, Integer cohort, MemberRole role, Part part) {
        Objects.requireNonNull(role);
        if (cohort != null && cohort <= 0) throw new IllegalArgumentException("기수는 양수여야 합니다.");
        if (role == MemberRole.OB ? part != null : !Integer.valueOf(14).equals(cohort) || part == null)
            throw new IllegalArgumentException("OB는 파트 없이, 14기는 기수 14와 파트를 지정해야 합니다.");
        EventMember member = new EventMember();
        member.event = Objects.requireNonNull(event);
        member.user = Objects.requireNonNull(user);
        member.displayName = DomainChecks.text(displayName, 50, "displayName");
        member.cohort = cohort;
        member.role = role;
        member.part = part;
        return member;
    }
}
