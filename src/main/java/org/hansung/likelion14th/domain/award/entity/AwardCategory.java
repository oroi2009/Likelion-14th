package org.hansung.likelion14th.domain.award.entity;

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
@Table(name = "award_categories", uniqueConstraints = {
    @UniqueConstraint(name = "uk_category_event_id", columnNames = {"event_id", "id"}),
    @UniqueConstraint(name = "uk_category_event_order", columnNames = {"event_id", "sort_order"})
}, check = @CheckConstraint(constraint = "sort_order >= 0"))
public class AwardCategory extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false, updatable = false)
    private Event event;

    @Column(name = "title", nullable = false, length = 100)
    private String title;

    @Lob
    @Column(name = "description", nullable = false)
    private String description;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public static AwardCategory create(Event event, String title, String description, int sortOrder) {
        AwardCategory category = new AwardCategory();
        category.event = Objects.requireNonNull(event);
        category.title = DomainChecks.text(title, 100, "title");
        category.description = DomainChecks.text(description, Integer.MAX_VALUE, "description");
        category.sortOrder = DomainChecks.nonNegative(sortOrder);
        return category;
    }
}
