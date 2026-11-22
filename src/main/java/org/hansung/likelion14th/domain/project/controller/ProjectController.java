package org.hansung.likelion14th.domain.project.controller;

import java.util.List;
import org.hansung.likelion14th.domain.project.dto.response.MyProjectVoteResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.hansung.likelion14th.domain.project.dto.request.SubmitProjectVoteRequest;
import org.hansung.likelion14th.domain.project.dto.response.ProjectVoteResponse;
import org.hansung.likelion14th.domain.project.service.ProjectVoteService;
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
    private final ProjectVoteService votes;

    @PostMapping("/votes/me")
    @ResponseStatus(HttpStatus.CREATED)
    public SuccessResponse<ProjectVoteResponse> submitVote(@AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody SubmitProjectVoteRequest request) {
        return SuccessResponse.created(votes.submit(user.userId(), request));
    }

    @GetMapping("/votes/me")
    public SuccessResponse<MyProjectVoteResponse> getMyVote(@AuthenticationPrincipal LoginUser user) {
        return SuccessResponse.ok(votes.getMyVote(user.userId()));
    }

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
