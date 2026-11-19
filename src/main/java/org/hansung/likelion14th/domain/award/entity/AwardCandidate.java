package org.hansung.likelion14th.domain.award.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.hansung.likelion14th.domain.common.DomainChecks;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "award_candidates", uniqueConstraints = @UniqueConstraint(name = "uk_award_candidate_name", columnNames = "name"))
public class AwardCandidate extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 50)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "part", length = 16)
    private CandidatePart part;

    public static AwardCandidate create(String name, CandidatePart part) {
        AwardCandidate candidate = new AwardCandidate();
        candidate.name = DomainChecks.text(name, 50, "name");
        candidate.part = part;
        return candidate;
    }
}
