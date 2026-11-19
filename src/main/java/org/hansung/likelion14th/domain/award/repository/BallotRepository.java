package org.hansung.likelion14th.domain.award.repository;

import org.hansung.likelion14th.domain.award.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BallotRepository extends JpaRepository<Ballot, Long> {
    boolean existsByVoterId(Long voterId);
}
