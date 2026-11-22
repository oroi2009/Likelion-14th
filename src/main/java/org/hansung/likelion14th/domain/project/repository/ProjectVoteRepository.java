package org.hansung.likelion14th.domain.project.repository;

import org.hansung.likelion14th.domain.project.entity.ProjectVote;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectVoteRepository extends JpaRepository<ProjectVote, Long> {
    boolean existsByVoterId(Long voterId);
}
