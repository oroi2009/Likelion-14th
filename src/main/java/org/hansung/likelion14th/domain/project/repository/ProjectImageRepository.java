package org.hansung.likelion14th.domain.project.repository;

import org.hansung.likelion14th.domain.project.entity.ProjectImage;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ProjectImageRepository extends JpaRepository<ProjectImage, Long> {
    List<ProjectImage> findByProjectIdOrderBySortOrderAscIdAsc(Long projectId);
}
