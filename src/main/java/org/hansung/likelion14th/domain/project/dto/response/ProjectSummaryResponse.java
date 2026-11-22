package org.hansung.likelion14th.domain.project.dto.response;

import org.hansung.likelion14th.domain.project.repository.ProjectCardProjection;

public record ProjectSummaryResponse(Long projectId, String name, String tagline, String thumbnailUrl) {
    public static ProjectSummaryResponse of(ProjectCardProjection project, String thumbnailUrl) {
        return new ProjectSummaryResponse(project.getProjectId(), project.getName(), project.getTagline(), thumbnailUrl);
    }
}
