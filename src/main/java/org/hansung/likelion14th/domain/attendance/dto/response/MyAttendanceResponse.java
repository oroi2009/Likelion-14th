package org.hansung.likelion14th.domain.attendance.dto.response;

import org.hansung.likelion14th.domain.attendance.entity.ObResponse;

public record MyAttendanceResponse(boolean submitted, AttendanceResponse response) {
    public static MyAttendanceResponse from(ObResponse response) {
        return new MyAttendanceResponse(true, AttendanceResponse.from(response));
    }

    public static MyAttendanceResponse notSubmitted() {
        return new MyAttendanceResponse(false, null);
    }
}
