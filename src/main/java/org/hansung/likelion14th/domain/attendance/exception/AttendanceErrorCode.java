package org.hansung.likelion14th.domain.attendance.exception;

import static org.hansung.likelion14th.global.constant.StaticValue.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.hansung.likelion14th.global.response.code.BaseResponseCode;

@Getter
@AllArgsConstructor
public enum AttendanceErrorCode implements BaseResponseCode {
    ATTENDANCE_ALREADY_SUBMITTED("ATTENDANCE_409_1", CONFLICT, "이미 참석 응답을 제출했습니다."),
    INVALID_ATTENDANCE_ARRIVAL("ATTENDANCE_400_1", BAD_REQUEST, "불참 시 지각할 수 없으며, 지각하는 경우에만 예상 도착 시간을 입력해야 합니다.");

    private final String code;
    private final int httpStatus;
    private final String message;
}
