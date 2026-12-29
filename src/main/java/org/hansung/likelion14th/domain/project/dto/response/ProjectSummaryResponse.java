package org.hansung.likelion14th.domain.project.dto.response;

import org.hansung.likelion14th.domain.project.repository.ProjectCardProjection;
import org.hansung.likelion14th.domain.project.service.ProjectData;

public record ProjectSummaryResponse(Long projectId, String name, String tagline, String thumbnailUrl) {
    public static ProjectSummaryResponse of(ProjectCardProjection project, String thumbnailUrl) {
        return new ProjectSummaryResponse(project.getProjectId(), project.getName(), project.getTagline(), thumbnailUrl);
    }

    public static ProjectSummaryResponse of(ProjectData.Card card, String thumbnailUrl) {
        return new ProjectSummaryResponse(card.projectId(), card.name(), card.tagline(), thumbnailUrl);
    }
}
