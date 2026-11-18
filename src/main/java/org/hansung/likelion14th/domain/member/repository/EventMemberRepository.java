package org.hansung.likelion14th.domain.member.repository;
import org.hansung.likelion14th.domain.member.entity.EventMember;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface EventMemberRepository extends JpaRepository<EventMember, Long> {
    boolean existsByEventIdAndUserId(Long eventId, Long userId);

    Optional<EventMember> findByEventIdAndUserId(Long eventId, Long userId);
}
