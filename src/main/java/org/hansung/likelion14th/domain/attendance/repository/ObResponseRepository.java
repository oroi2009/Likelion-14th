package org.hansung.likelion14th.domain.attendance.repository;

import org.hansung.likelion14th.domain.attendance.entity.ObResponse;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface ObResponseRepository extends JpaRepository<ObResponse, Long> {
    boolean existsByMemberId(Long memberId);

    Optional<ObResponse> findByMemberId(Long memberId);
}
