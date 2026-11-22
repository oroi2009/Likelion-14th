package org.hansung.likelion14th.domain.project.service;

import java.util.List;
import org.hansung.likelion14th.domain.project.dto.response.ProjectDetailResponse;
import org.hansung.likelion14th.domain.project.dto.response.ProjectImageResponse;
import org.hansung.likelion14th.domain.project.repository.ProjectImageRepository;
import org.hansung.likelion14th.domain.project.exception.ProjectErrorCode;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.project.dto.response.ProjectSummaryResponse;
import org.hansung.likelion14th.domain.project.repository.ProjectRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectService {
    private final MemberRepository members;
    private final ProjectRepository projects;
    private final ProjectImageUrlResolver imageUrls;
    private final ProjectImageRepository images;

    public List<ProjectSummaryResponse> getProjects(Long userId) {
        requireOb(userId);
        return projects.findCards().stream()
                .map(project -> ProjectSummaryResponse.of(project, imageUrls.resolve(project.getObjectKey())))
                .toList();
    }

    public ProjectDetailResponse getProject(Long userId, Long projectId) {
        requireOb(userId);
        var project = projects.findById(projectId)
                .orElseThrow(() -> new BaseException(ProjectErrorCode.PROJECT_NOT_FOUND));
        var imageList = images.findByProjectIdOrderBySortOrderAscIdAsc(projectId).stream()
                .map(image -> ProjectImageResponse.of(image, imageUrls.resolve(image.getObjectKey())))
                .toList();
        return ProjectDetailResponse.of(project, imageList);
    }

    private void requireOb(Long userId) {
        var member = members.findByUserId(userId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST));
        if (member.getRole() != MemberRole.OB) throw new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST);
    }
}
