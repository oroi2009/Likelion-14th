package org.hansung.likelion14th.domain.rollingpaper.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.hansung.likelion14th.domain.common.DomainChecks;
import org.hansung.likelion14th.domain.event.entity.Event;
import org.hansung.likelion14th.domain.member.entity.EventMember;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "rolling_messages", uniqueConstraints = {
    @UniqueConstraint(name = "uk_rolling_request", columnNames = {"request_id"})
}, indexes = {
    @Index(name = "idx_rolling_recipient_created", columnList = "recipient_member_id, created_at, id")
}, check = @CheckConstraint(constraint = "is_anonymous = true and char_length(trim(body)) between 1 and 300"))
public class RollingMessage extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false, updatable = false)
    private Event event;

    @Column(name = "sender_member_id", nullable = false)
    private Long senderId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(name = "event_id", referencedColumnName = "event_id", insertable = false, updatable = false),
        @JoinColumn(name = "sender_member_id", referencedColumnName = "id", insertable = false, updatable = false)
    })
    private EventMember sender;

    @Column(name = "recipient_member_id", nullable = false)
    private Long recipientId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
        @JoinColumn(name = "event_id", referencedColumnName = "event_id", insertable = false, updatable = false),
        @JoinColumn(name = "recipient_member_id", referencedColumnName = "id", insertable = false, updatable = false)
    })
    private EventMember recipient;

    @NotBlank
    @Size(max = 300)
    @Column(name = "body", nullable = false, length = 300)
    private String body;

    @org.hibernate.annotations.ColumnDefault("true")
    @Column(name = "is_anonymous", nullable = false)
    private boolean anonymous;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(name = "request_id", nullable = false, length = 36, updatable = false)
    private java.util.UUID requestId;

    public static RollingMessage create(EventMember sender, EventMember recipient, String body, java.util.UUID requestId) {
        DomainChecks.sameEvent(sender.getEvent(), recipient.getEvent());
        RollingMessage message = new RollingMessage();
        message.event = sender.getEvent();
        message.senderId = DomainChecks.persisted(sender.getId());
        message.sender = sender;
        message.recipientId = DomainChecks.persisted(recipient.getId());
        message.recipient = recipient;
        message.body = DomainChecks.text(body, 300, "body");
        message.anonymous = true;
        message.requestId = Objects.requireNonNull(requestId);
        return message;
    }
}
