package org.hansung.likelion14th.domain.user.repository;

import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.global.security.LoginUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByKakaoSubject(String kakaoSubject);

    /** 인증 필터용: 계정 존재와 프로필(회원 ID·역할)을 SQL 하나로 읽는다. 계정이 없으면 비어 있다. */
    @Query("""
            select new org.hansung.likelion14th.global.security.LoginUser(u.id, m.id, m.role)
            from User u left join Member m on m.user = u
            where u.id = :userId""")
    Optional<LoginUser> findLoginUser(@Param("userId") Long userId);
}
