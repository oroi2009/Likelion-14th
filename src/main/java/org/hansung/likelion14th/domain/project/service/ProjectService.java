package org.hansung.likelion14th.domain.project.service;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.project.dto.response.ProjectDetailResponse;
import org.hansung.likelion14th.domain.project.dto.response.ProjectImageResponse;
import org.hansung.likelion14th.domain.project.dto.response.ProjectSummaryResponse;
import org.hansung.likelion14th.domain.project.exception.ProjectErrorCode;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.hansung.likelion14th.global.security.LoginUser;
import org.springframework.stereotype.Service;

/**
 * 프로젝트 목록·상세 조회. 트랜잭션을 걸지 않는다(ADR-0013).
 *
 * <p>순서: 권한 확인 → 캐시({@link ProjectCache}) → 이미지 URL 조립. 권한이 없으면(403) DB 커넥션을 빌리지 않고,
 * 캐시에 적중해도 빌리지 않는다. 미적중일 때만 {@link ProjectReader}가 읽기 전용 트랜잭션을 연다.
 */
@Service
@RequiredArgsConstructor
public class ProjectService {
    private final ProjectCache cache;
    private final ProjectImageUrlResolver imageUrls;

    public List<ProjectSummaryResponse> getProjects(LoginUser user) {
        requireOb(user);
        return cache.cards().cards().stream()
                .map(card -> ProjectSummaryResponse.of(card, imageUrls.resolve(card.objectKey())))
                .toList();
    }

    public ProjectDetailResponse getProject(LoginUser user, Long projectId) {
        requireOb(user);
        var project = cache.detail(projectId)
                .orElseThrow(() -> new BaseException(ProjectErrorCode.PROJECT_NOT_FOUND));
        var imageList = project.images().stream()
                .map(image -> ProjectImageResponse.of(image, imageUrls.resolve(image.objectKey())))
                .toList();
        return ProjectDetailResponse.of(project, imageList);
    }

    // 인증 필터가 채운 역할로 확인한다. 캐시를 켜면 최대 TTL 전의 역할이다(ADR-0012).
    private void requireOb(LoginUser user) {
        if (user == null || !user.is(MemberRole.OB)) throw new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST);
    }
}
