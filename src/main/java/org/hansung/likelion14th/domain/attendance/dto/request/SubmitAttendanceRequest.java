package org.hansung.likelion14th.domain.attendance.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import org.hansung.likelion14th.domain.attendance.entity.Attendance;

public record SubmitAttendanceRequest(
        @NotBlank @Size(max = 50) String name,
        @NotNull @Positive Integer cohort,
        @NotNull Attendance attendance,
        @NotNull Boolean late,
        LocalDateTime expectedArrivalAt
) {}
