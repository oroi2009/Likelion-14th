package org.hansung.likelion14th.domain.project.service;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.project.repository.ProjectImageRepository;
import org.hansung.likelion14th.domain.project.repository.ProjectRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 캐시 미적중일 때만 부르는 DB 조회(ADR-0013 "트랜잭션 경계").
 *
 * <p>트랜잭션은 여기에만 둔다. {@link ProjectService}가 트랜잭션을 열면 캐시에 적중해도 커넥션을 빌린다.
 * 같은 클래스 안의 메서드 호출은 트랜잭션 프록시를 거치지 않으므로 별도 빈으로 나눈다.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectReader {
    private final ProjectRepository projects;
    private final ProjectImageRepository images;

    /** SQL 1개(프로젝트 + 대표 이미지 조인). */
    public ProjectData.Cards loadCards() {
        return new ProjectData.Cards(projects.findCards().stream()
                .map(card -> new ProjectData.Card(card.getProjectId(), card.getName(), card.getTagline(), card.getObjectKey()))
                .toList());
    }

    /** SQL 2개(프로젝트, 이미지 목록). 없는 ID면 비어 있다. */
    public Optional<ProjectData.Detail> loadDetail(Long projectId) {
        return projects.findById(projectId).map(project -> new ProjectData.Detail(
                project.getId(), project.getName(), project.getTagline(), project.getDescription(),
                images.findByProjectIdOrderBySortOrderAscIdAsc(projectId).stream()
                        .map(image -> new ProjectData.Image(image.getId(), image.getObjectKey(), image.getAltText(), image.getSortOrder()))
                        .toList()));
    }
}
