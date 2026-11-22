package org.hansung.likelion14th.domain.project.controller;

import java.util.List;
import jakarta.validation.constraints.Positive;
import org.hansung.likelion14th.domain.project.dto.response.ProjectDetailResponse;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.project.dto.response.ProjectSummaryResponse;
import org.hansung.likelion14th.domain.project.service.ProjectService;
import org.hansung.likelion14th.global.response.SuccessResponse;
import org.hansung.likelion14th.global.security.LoginUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/projects")
@RequiredArgsConstructor
public class ProjectController {
    private final ProjectService projects;

    @GetMapping
    public SuccessResponse<List<ProjectSummaryResponse>> getProjects(@AuthenticationPrincipal LoginUser user) {
        return SuccessResponse.ok(projects.getProjects(user.userId()));
    }

    @GetMapping("/{projectId}")
    public SuccessResponse<ProjectDetailResponse> getProject(@AuthenticationPrincipal LoginUser user,
            @PathVariable @Positive Long projectId) {
        return SuccessResponse.ok(projects.getProject(user.userId(), projectId));
    }
}
