package org.hansung.likelion14th.domain.project.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.hansung.likelion14th.domain.project.entity.ProjectVote;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectVoteRepository extends JpaRepository<ProjectVote, Long> {
    boolean existsByVoterId(Long voterId);

    @Query("""
            select p.id as projectId, p.name as name, p.tagline as tagline, i.objectKey as objectKey
            from ProjectVote v join v.project p left join ProjectImage i on i.project = p
                and i.sortOrder = (select min(other.sortOrder) from ProjectImage other where other.project = p)
            where v.voterId = :voterId
            """)
    Optional<ProjectCardProjection> findSelectedProjectByVoterId(@Param("voterId") Long voterId);
}
