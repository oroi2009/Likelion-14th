package org.hansung.likelion14th.domain.award.entity;

import org.hansung.likelion14th.domain.member.entity.Part;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.hansung.likelion14th.domain.common.DomainChecks;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "award_candidates")
public class AwardCandidate extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 50)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "part", nullable = false, length = 16)
    private Part part;

    public static AwardCandidate create(String name, Part part) {
        AwardCandidate candidate = new AwardCandidate();
        candidate.name = DomainChecks.text(name, 50, "name");
        candidate.part = Objects.requireNonNull(part);
        return candidate;
    }
}
