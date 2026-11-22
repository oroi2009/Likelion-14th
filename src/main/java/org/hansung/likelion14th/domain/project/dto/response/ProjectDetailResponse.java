package org.hansung.likelion14th.domain.project.dto.response;

import java.util.List;
import org.hansung.likelion14th.domain.project.entity.Project;

public record ProjectDetailResponse(Long projectId, String name, String tagline,
                                    String description, List<ProjectImageResponse> images) {
    public static ProjectDetailResponse of(Project project, List<ProjectImageResponse> images) {
        return new ProjectDetailResponse(project.getId(), project.getName(), project.getTagline(),
                project.getDescription(), List.copyOf(images));
    }
}
