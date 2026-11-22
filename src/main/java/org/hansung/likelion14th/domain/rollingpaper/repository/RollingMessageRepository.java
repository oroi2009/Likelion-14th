package org.hansung.likelion14th.domain.rollingpaper.repository;

import java.util.Optional;
import java.util.List;
import org.hansung.likelion14th.domain.rollingpaper.dto.response.ReceivedRollingMessageResponse;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.UUID;
import org.hansung.likelion14th.domain.rollingpaper.entity.RollingMessage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RollingMessageRepository extends JpaRepository<RollingMessage, Long> {
    @Query("""
            select new org.hansung.likelion14th.domain.rollingpaper.dto.response.ReceivedRollingMessageResponse(
                m.id, m.body, m.anonymous,
                case when m.anonymous = true then null else sender.displayName end, m.createdAt)
            from RollingMessage m join m.sender sender
            where m.recipientId = :recipientId
            order by m.createdAt desc, m.id desc
            """)
    List<ReceivedRollingMessageResponse> findReceivedMessages(@Param("recipientId") Long recipientId);

    Optional<RollingMessage> findByRequestId(UUID requestId);
}
