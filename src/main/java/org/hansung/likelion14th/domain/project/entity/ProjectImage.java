package org.hansung.likelion14th.domain.project.entity;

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
@Table(name = "project_images", uniqueConstraints = {
    @UniqueConstraint(name = "uk_project_image_order", columnNames = {"project_id", "sort_order"})
}, check = @CheckConstraint(constraint = "sort_order >= 0"))
public class ProjectImage extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    @Lob
    @Column(name = "image_url", nullable = false)
    private String imageUrl;

    @Column(name = "alt_text", nullable = true, length = 255)
    private String altText;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public static ProjectImage create(Project project, String imageUrl, String altText, int sortOrder) {
        ProjectImage image = new ProjectImage();
        image.project = Objects.requireNonNull(project);
        image.imageUrl = DomainChecks.text(imageUrl, Integer.MAX_VALUE, "imageUrl");
        image.altText = altText;
        image.sortOrder = DomainChecks.nonNegative(sortOrder);
        return image;
    }
}
