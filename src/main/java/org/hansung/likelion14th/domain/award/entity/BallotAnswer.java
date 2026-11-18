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
@Table(name = "ballot_answers", indexes = {
    @Index(name = "idx_answer_count", columnList = "category_id, candidate_id")
})
public class BallotAnswer extends BaseEntity {
    @EmbeddedId
    private BallotAnswerId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ballot_id", referencedColumnName = "id", insertable = false, updatable = false)
    private Ballot ballot;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", referencedColumnName = "id", insertable = false, updatable = false)
    private AwardCategory category;

    @Column(name = "candidate_id", nullable = false)
    private Long candidateId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "candidate_id", referencedColumnName = "id", insertable = false, updatable = false)
    private AwardCandidate candidate;

    public static BallotAnswer create(Ballot ballot, AwardCategory category, AwardCandidate candidate) {
        BallotAnswer answer = new BallotAnswer();
        answer.id = new BallotAnswerId(DomainChecks.persisted(ballot.getId()), DomainChecks.persisted(category.getId()));
        answer.ballot = ballot;
        answer.category = category;
        answer.candidateId = DomainChecks.persisted(candidate.getId());
        answer.candidate = candidate;
        return answer;
    }
}
