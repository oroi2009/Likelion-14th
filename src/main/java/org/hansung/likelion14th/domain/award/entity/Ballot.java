package org.hansung.likelion14th.domain.award.entity;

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
@Table(name = "ballots", uniqueConstraints = {
    @UniqueConstraint(name = "uk_ballot_event_id", columnNames = {"event_id", "id"}),
    @UniqueConstraint(name = "uk_ballot_voter", columnNames = {"voter_member_id"})
})
public class Ballot extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false, updatable = false)
    private Event event;

    @Column(name = "voter_member_id", nullable = false)
    private Long voterId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(name = "event_id", referencedColumnName = "event_id", insertable = false, updatable = false),
        @JoinColumn(name = "voter_member_id", referencedColumnName = "id", insertable = false, updatable = false)
    })
    private EventMember voter;

    @Column(name = "submitted_at", nullable = false)
    private LocalDateTime submittedAt;

    public static Ballot create(EventMember voter, LocalDateTime submittedAt) {
        Ballot ballot = new Ballot();
        ballot.event = voter.getEvent();
        ballot.voterId = DomainChecks.persisted(voter.getId());
        ballot.voter = voter;
        ballot.submittedAt = Objects.requireNonNull(submittedAt);
        return ballot;
    }
}
