package org.hansung.likelion14th.domain.member.service;

import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.event.repository.EventRepository;
import org.hansung.likelion14th.domain.member.dto.request.CreateProfileRequest;
import org.hansung.likelion14th.domain.member.dto.response.ProfileResponse;
import org.hansung.likelion14th.domain.member.entity.EventMember;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.repository.EventMemberRepository;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EventMemberService {
    private final EventRepository events;
    private final EventMemberRepository members;
    private final UserRepository users;

    public ProfileResponse get(Long eventId, Long userId) {
        if (!events.existsById(eventId)) throw new BaseException(ErrorResponseCode.EVENT_NOT_FOUND);
        return members.findByEventIdAndUserId(eventId, userId)
                .map(ProfileResponse::from)
                .orElseGet(ProfileResponse::incomplete);
    }

    @Transactional
    public ProfileResponse create(Long eventId, Long userId, CreateProfileRequest request) {
        var event = events.findById(eventId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.EVENT_NOT_FOUND));
        var user = users.findById(userId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.UNAUTHORIZED_REQUEST));
        if (members.existsByEventIdAndUserId(eventId, userId)) {
            throw new BaseException(ErrorResponseCode.PROFILE_ALREADY_EXISTS);
        }
        boolean ob = request.role() == MemberRole.OB;
        if (ob ? request.part() != null : request.part() == null) {
            throw new BaseException(ErrorResponseCode.INVALID_PROFILE_PART);
        }
        // 행사 내 자기신고 역할이다. 운영 도구의 관리자 권한으로 자동 승격하지 않는다.
        var member = EventMember.create(event, user, request.displayName(), ob ? null : 14,
                request.role(), request.part());
        try {
            return ProfileResponse.from(members.saveAndFlush(member));
        } catch (DataIntegrityViolationException exception) {
            // 사전 조회 이후 동시에 제출된 경우에도 DB UNIQUE가 최종 보장한다.
            // 다른 FK/제약 오류까지 중복 프로필로 숨기지 않는다.
            if (isDuplicateProfile(exception)) {
                throw new BaseException(ErrorResponseCode.PROFILE_ALREADY_EXISTS);
            }
            throw exception;
        }
    }

    private boolean isDuplicateProfile(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return name != null && name.toLowerCase(Locale.ROOT).contains("uk_member_event_user");
            }
        }
        return false;
    }
}
