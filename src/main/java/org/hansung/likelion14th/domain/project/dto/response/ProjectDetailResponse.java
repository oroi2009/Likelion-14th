package org.hansung.likelion14th.domain.project.dto.response;

import java.util.List;
import org.hansung.likelion14th.domain.project.service.ProjectData;

public record ProjectDetailResponse(Long projectId, String name, String tagline,
                                    String description, List<ProjectImageResponse> images) {
    public static ProjectDetailResponse of(ProjectData.Detail project, List<ProjectImageResponse> images) {
        return new ProjectDetailResponse(project.projectId(), project.name(), project.tagline(),
                project.description(), List.copyOf(images));
    }
}
