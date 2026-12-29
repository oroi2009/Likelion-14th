package org.hansung.likelion14th.domain.project.dto.response;

import org.hansung.likelion14th.domain.project.service.ProjectData;

public record ProjectImageResponse(Long imageId, String imageUrl, String altText, int sortOrder) {
    public static ProjectImageResponse of(ProjectData.Image image, String imageUrl) {
        return new ProjectImageResponse(image.imageId(), imageUrl, image.altText(), image.sortOrder());
    }
}
