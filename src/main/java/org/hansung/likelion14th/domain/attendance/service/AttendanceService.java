package org.hansung.likelion14th.domain.attendance.service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.attendance.dto.request.SubmitAttendanceRequest;
import org.hansung.likelion14th.domain.attendance.dto.response.AttendanceResponse;
import org.hansung.likelion14th.domain.attendance.dto.response.MyAttendanceResponse;
import org.hansung.likelion14th.domain.attendance.entity.Attendance;
import org.hansung.likelion14th.domain.attendance.entity.ObResponse;
import org.hansung.likelion14th.domain.attendance.repository.ObResponseRepository;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.entity.Member;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.hansung.likelion14th.domain.attendance.exception.AttendanceErrorCode;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AttendanceService {
    private final MemberRepository members;
    private final ObResponseRepository responses;

    @Transactional(readOnly = true)
    public MyAttendanceResponse getMine(Long userId) {
        var member = requireObMember(userId);
        return responses.findByMemberId(member.getId())
                .map(MyAttendanceResponse::from)
                .orElseGet(MyAttendanceResponse::notSubmitted);
    }

    @Transactional
    public AttendanceResponse submit(Long userId, SubmitAttendanceRequest request) {
        var member = requireObMember(userId);
        if (responses.existsByMemberId(member.getId())) {
            throw new BaseException(AttendanceErrorCode.ATTENDANCE_ALREADY_SUBMITTED);
        }
        if ((request.attendance() == Attendance.ABSENT && request.late())
                || (request.late() != (request.expectedArrivalAt() != null))) {
            throw new BaseException(AttendanceErrorCode.INVALID_ATTENDANCE_ARRIVAL);
        }
        // 이름·기수는 참석 응답의 입력값을 보존하며 기존 프로필을 변경하지 않는다.
        var response = ObResponse.create(member, request.name(), request.cohort(), request.attendance(),
                request.late(), request.expectedArrivalAt(), LocalDateTime.now(ZoneId.of("Asia/Seoul")));
        try {
            return AttendanceResponse.from(responses.saveAndFlush(response));
        } catch (DataIntegrityViolationException exception) {
            // 동시에 사전 조회를 통과한 요청도 회원별 UNIQUE 제약으로 한 건만 저장한다.
            if (isDuplicateResponse(exception)) {
                throw new BaseException(AttendanceErrorCode.ATTENDANCE_ALREADY_SUBMITTED);
            }
            throw exception;
        }
    }

    private Member requireObMember(Long userId) {
        var member = members.findByUserId(userId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST));
        if (member.getRole() != MemberRole.OB) {
            throw new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST);
        }
        return member;
    }

    private boolean isDuplicateResponse(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return name != null && name.toLowerCase(Locale.ROOT).contains("uk_ob_member");
            }
        }
        return false;
    }
}
