package org.hansung.likelion14th.domain.event.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.hansung.likelion14th.domain.common.DomainChecks;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "events", check = @CheckConstraint(constraint = "fee_amount >= 0 and vote_opens_at < vote_closes_at and message_opens_at < message_closes_at and rsvp_opens_at < rsvp_closes_at and project_vote_opens_at < project_vote_closes_at"))
public class Event extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Size(max = 120)
    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "starts_at", nullable = false)
    private LocalDateTime startsAt;

    @Column(name = "venue", nullable = true, length = 255)
    private String venue;

    @PositiveOrZero
    @Column(name = "fee_amount", nullable = false)
    private int feeAmount;

    @Lob
    @Column(name = "payment_guide", nullable = true)
    private String paymentGuide;

    @Column(name = "vote_opens_at", nullable = false)
    private LocalDateTime voteOpensAt;

    @Column(name = "vote_closes_at", nullable = false)
    private LocalDateTime voteClosesAt;

    @Column(name = "message_opens_at", nullable = false)
    private LocalDateTime messageOpensAt;

    @Column(name = "message_closes_at", nullable = false)
    private LocalDateTime messageClosesAt;

    @Column(name = "rsvp_opens_at", nullable = false)
    private LocalDateTime rsvpOpensAt;

    @Column(name = "rsvp_closes_at", nullable = false)
    private LocalDateTime rsvpClosesAt;

    @Column(name = "project_vote_opens_at", nullable = false)
    private LocalDateTime projectVoteOpensAt;

    @Column(name = "project_vote_closes_at", nullable = false)
    private LocalDateTime projectVoteClosesAt;

    public static Event create(String name, LocalDateTime startsAt, String venue, int feeAmount,
                               String paymentGuide, LocalDateTime voteOpensAt, LocalDateTime voteClosesAt,
                               LocalDateTime messageOpensAt, LocalDateTime messageClosesAt,
                               LocalDateTime rsvpOpensAt, LocalDateTime rsvpClosesAt,
                               LocalDateTime projectVoteOpensAt, LocalDateTime projectVoteClosesAt) {
        DomainChecks.period(voteOpensAt, voteClosesAt);
        DomainChecks.period(messageOpensAt, messageClosesAt);
        DomainChecks.period(rsvpOpensAt, rsvpClosesAt);
        DomainChecks.period(projectVoteOpensAt, projectVoteClosesAt);
        Event event = new Event();
        event.name = DomainChecks.text(name, 120, "name");
        event.startsAt = Objects.requireNonNull(startsAt);
        event.venue = venue;
        event.feeAmount = DomainChecks.nonNegative(feeAmount);
        event.paymentGuide = paymentGuide;
        event.voteOpensAt = voteOpensAt;
        event.voteClosesAt = voteClosesAt;
        event.messageOpensAt = messageOpensAt;
        event.messageClosesAt = messageClosesAt;
        event.rsvpOpensAt = rsvpOpensAt;
        event.rsvpClosesAt = rsvpClosesAt;
        event.projectVoteOpensAt = projectVoteOpensAt;
        event.projectVoteClosesAt = projectVoteClosesAt;
        return event;
    }
}
