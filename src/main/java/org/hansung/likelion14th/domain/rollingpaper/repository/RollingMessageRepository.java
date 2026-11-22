package org.hansung.likelion14th.domain.rollingpaper.repository;

import java.util.Optional;
import java.util.UUID;
import org.hansung.likelion14th.domain.rollingpaper.entity.RollingMessage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RollingMessageRepository extends JpaRepository<RollingMessage, Long> {
    Optional<RollingMessage> findByRequestId(UUID requestId);
}
