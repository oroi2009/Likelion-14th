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

    @Column(name = "object_key", nullable = false, length = 1024)
    private String objectKey;

    @Column(name = "alt_text", nullable = true, length = 255)
    private String altText;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public static ProjectImage create(Project project, String objectKey, String altText, int sortOrder) {
        ProjectImage image = new ProjectImage();
        image.project = Objects.requireNonNull(project);
        String key = DomainChecks.text(objectKey, 1024, "objectKey");
        if (!key.equals(objectKey) || key.startsWith("/") || key.contains("://") || key.contains("\\")
                || key.codePoints().anyMatch(Character::isISOControl)
                || key.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 1024
                || java.util.Arrays.stream(key.split("/", -1)).anyMatch(segment -> segment.equals(".") || segment.equals(".."))) {
            throw new IllegalArgumentException("유효한 S3 object key를 입력해주세요.");
        }
        image.objectKey = key;
        image.altText = altText;
        image.sortOrder = DomainChecks.nonNegative(sortOrder);
        return image;
    }
}
