package org.hansung.likelion14th.domain.user.repository;

import org.hansung.likelion14th.domain.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByKakaoSubject(String kakaoSubject);
}
