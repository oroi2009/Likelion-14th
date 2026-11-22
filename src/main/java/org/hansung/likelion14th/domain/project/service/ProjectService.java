package org.hansung.likelion14th.domain.project.service;

import java.util.List;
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

    public List<ProjectSummaryResponse> getProjects(Long userId) {
        var member = members.findByUserId(userId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST));
        if (member.getRole() != MemberRole.OB) throw new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST);
        return projects.findCards().stream()
                .map(project -> ProjectSummaryResponse.of(project, imageUrls.resolve(project.getObjectKey())))
                .toList();
    }
}
