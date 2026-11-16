package org.hansung.likelion14th.domain.award.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.hansung.likelion14th.domain.common.DomainChecks;
import org.hansung.likelion14th.domain.event.entity.Event;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "ballot_answers", indexes = {
    @Index(name = "idx_answer_count", columnList = "event_id, category_id, candidate_id")
})
public class BallotAnswer extends BaseEntity {
    @EmbeddedId
    private BallotAnswerId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false, updatable = false)
    private Event event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(name = "event_id", referencedColumnName = "event_id", insertable = false, updatable = false),
        @JoinColumn(name = "ballot_id", referencedColumnName = "id", insertable = false, updatable = false)
    })
    private Ballot ballot;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(name = "event_id", referencedColumnName = "event_id", insertable = false, updatable = false),
        @JoinColumn(name = "category_id", referencedColumnName = "id", insertable = false, updatable = false)
    })
    private AwardCategory category;

    @Column(name = "candidate_id", nullable = false)
    private Long candidateId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(name = "event_id", referencedColumnName = "event_id", insertable = false, updatable = false),
        @JoinColumn(name = "candidate_id", referencedColumnName = "id", insertable = false, updatable = false)
    })
    private AwardCandidate candidate;

    public static BallotAnswer create(Ballot ballot, AwardCategory category, AwardCandidate candidate) {
        DomainChecks.sameEvent(ballot.getEvent(), category.getEvent());
        DomainChecks.sameEvent(ballot.getEvent(), candidate.getEvent());
        BallotAnswer answer = new BallotAnswer();
        answer.id = new BallotAnswerId(DomainChecks.persisted(ballot.getId()), DomainChecks.persisted(category.getId()));
        answer.event = ballot.getEvent();
        answer.ballot = ballot;
        answer.category = category;
        answer.candidateId = DomainChecks.persisted(candidate.getId());
        answer.candidate = candidate;
        return answer;
    }
}
