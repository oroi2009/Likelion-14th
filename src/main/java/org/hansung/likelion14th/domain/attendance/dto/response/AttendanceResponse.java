package org.hansung.likelion14th.domain.attendance.dto.response;

import java.time.LocalDateTime;
import org.hansung.likelion14th.domain.attendance.entity.ObResponse;

public record AttendanceResponse(
        Long responseId,
        String name,
        int cohort,
        String attendance,
        boolean late,
        LocalDateTime expectedArrivalAt,
        LocalDateTime submittedAt
) {
    public static AttendanceResponse from(ObResponse response) {
        return new AttendanceResponse(response.getId(), response.getName(), response.getCohort(),
                response.getAttendance().name(), response.isLate(), response.getExpectedArrivalAt(),
                response.getSubmittedAt());
    }
}
