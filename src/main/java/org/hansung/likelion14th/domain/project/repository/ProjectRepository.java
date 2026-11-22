package org.hansung.likelion14th.domain.project.repository;

import java.util.List;
import org.hansung.likelion14th.domain.project.entity.Project;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ProjectRepository extends JpaRepository<Project, Long> {
    @Query("""
            select p.id as projectId, p.name as name, p.tagline as tagline, i.objectKey as objectKey
            from Project p left join ProjectImage i on i.project = p
                and i.sortOrder = (select min(other.sortOrder) from ProjectImage other where other.project = p)
            order by p.sortOrder asc, p.id asc
            """)
    List<ProjectCardProjection> findCards();
}
