package org.hansung.likelion14th.domain.project.dto.response;

import org.hansung.likelion14th.domain.project.entity.ProjectImage;

public record ProjectImageResponse(Long imageId, String imageUrl, String altText, int sortOrder) {
    public static ProjectImageResponse of(ProjectImage image, String imageUrl) {
        return new ProjectImageResponse(image.getId(), imageUrl, image.getAltText(), image.getSortOrder());
    }
}
