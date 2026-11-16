package org.hansung.likelion14th.domain.award.entity;

import org.hansung.likelion14th.domain.member.entity.Part;
import jakarta.persistence.*;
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
@Table(name = "award_candidates", uniqueConstraints = {
    @UniqueConstraint(name = "uk_candidate_event_id", columnNames = {"event_id", "id"})
})
public class AwardCandidate extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false, updatable = false)
    private Event event;

    @Column(name = "name", nullable = false, length = 50)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "part", nullable = false, length = 16)
    private Part part;

    public static AwardCandidate create(Event event, String name, Part part) {
        AwardCandidate candidate = new AwardCandidate();
        candidate.event = Objects.requireNonNull(event);
        candidate.name = DomainChecks.text(name, 50, "name");
        candidate.part = Objects.requireNonNull(part);
        return candidate;
    }
}
