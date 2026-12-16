package org.hansung.likelion14th.domain.project.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.hansung.likelion14th.domain.common.DomainChecks;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "projects", uniqueConstraints = {
    @UniqueConstraint(name = "uk_project_order", columnNames = {"sort_order"})
}, check = @CheckConstraint(constraint = "sort_order >= 0"))
public class Project extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "tagline", nullable = false, length = 255)
    private String tagline;

    @Lob
    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @PositiveOrZero
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public static Project create(String name, String tagline, String description, int sortOrder) {
        Project project = new Project();
        project.name = DomainChecks.text(name, 120, "name");
        project.tagline = DomainChecks.text(tagline, 255, "tagline");
        project.description = DomainChecks.text(description, Integer.MAX_VALUE, "description");
        project.sortOrder = DomainChecks.nonNegative(sortOrder);
        return project;
    }
}
