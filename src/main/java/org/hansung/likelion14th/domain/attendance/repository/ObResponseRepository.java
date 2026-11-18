package org.hansung.likelion14th.domain.attendance.repository;

import org.hansung.likelion14th.domain.attendance.entity.ObResponse;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ObResponseRepository extends JpaRepository<ObResponse, Long> {
    boolean existsByMemberId(Long memberId);
}
