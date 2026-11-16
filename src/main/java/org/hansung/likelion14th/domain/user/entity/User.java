package org.hansung.likelion14th.domain.user.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.hansung.likelion14th.domain.common.DomainChecks;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "users", uniqueConstraints = {
    @UniqueConstraint(name = "uk_user_kakao_subject", columnNames = {"kakao_subject"})
})
public class User extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Size(max = 100)
    @Column(name = "kakao_subject", nullable = false, length = 100)
    private String kakaoSubject;

    public static User create(String kakaoSubject) {
        User user = new User();
        user.kakaoSubject = DomainChecks.text(kakaoSubject, 100, "kakaoSubject");
        return user;
    }
}
