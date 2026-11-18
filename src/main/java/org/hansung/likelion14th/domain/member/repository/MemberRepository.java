package org.hansung.likelion14th.domain.member.repository;
import org.hansung.likelion14th.domain.member.entity.Member;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface MemberRepository extends JpaRepository<Member, Long> {
    boolean existsByUserId(Long userId);

    Optional<Member> findByUserId(Long userId);
}
