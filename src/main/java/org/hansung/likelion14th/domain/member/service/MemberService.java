package org.hansung.likelion14th.domain.member.service;

import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.member.dto.request.CreateProfileRequest;
import org.hansung.likelion14th.domain.member.dto.response.ProfileResponse;
import org.hansung.likelion14th.domain.member.entity.Member;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.hansung.likelion14th.global.security.LoginUserResolver;
import org.hansung.likelion14th.domain.member.exception.MemberErrorCode;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MemberService {
    private final MemberRepository members;
    private final UserRepository users;
    private final LoginUserResolver loginUsers;

    public ProfileResponse get(Long userId) {
        return members.findByUserId(userId)
                .map(ProfileResponse::from)
                .orElseGet(ProfileResponse::incomplete);
    }

    @Transactional
    public ProfileResponse create(Long userId, CreateProfileRequest request) {
        var user = users.findById(userId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.UNAUTHORIZED_REQUEST));
        if (members.existsByUserId(userId)) {
            throw new BaseException(MemberErrorCode.PROFILE_ALREADY_EXISTS);
        }
        boolean ob = request.role() == MemberRole.OB;
        if (ob ? request.part() != null : request.part() == null) {
            throw new BaseException(MemberErrorCode.INVALID_PROFILE_PART);
        }
        // 행사 내 자기신고 역할이다. 운영 도구의 관리자 권한으로 자동 승격하지 않는다.
        var member = Member.create(user, request.displayName(), ob ? null : 14,
                request.role(), request.part());
        try {
            var saved = members.saveAndFlush(member);
            // 프로필 없는 계정은 캐시하지 않으므로 보험이다. 커밋된 뒤에만 지우고, 실패해도 가입은 유지한다.
            loginUsers.evictAfterCommit(userId);
            return ProfileResponse.from(saved);
        } catch (DataIntegrityViolationException exception) {
            // 사전 조회 이후 동시에 제출된 경우에도 DB UNIQUE가 최종 보장한다.
            // 다른 FK/제약 오류까지 중복 프로필로 숨기지 않는다.
            if (isDuplicateProfile(exception)) {
                throw new BaseException(MemberErrorCode.PROFILE_ALREADY_EXISTS);
            }
            throw exception;
        }
    }

    private boolean isDuplicateProfile(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return name != null && name.toLowerCase(Locale.ROOT).contains("uk_member_user");
            }
        }
        return false;
    }
}
