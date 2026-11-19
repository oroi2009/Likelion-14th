package org.hansung.likelion14th.domain.attendance.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.attendance.dto.request.SubmitAttendanceRequest;
import org.hansung.likelion14th.domain.attendance.dto.response.AttendanceResponse;
import org.hansung.likelion14th.domain.attendance.dto.response.MyAttendanceResponse;
import org.hansung.likelion14th.domain.attendance.service.AttendanceService;
import org.hansung.likelion14th.global.response.SuccessResponse;
import org.hansung.likelion14th.global.security.LoginUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/attendance")
@RequiredArgsConstructor
public class AttendanceController {
    private final AttendanceService attendanceService;

    @GetMapping("/me")
    public SuccessResponse<MyAttendanceResponse> getMine(@AuthenticationPrincipal LoginUser user) {
        return SuccessResponse.ok(attendanceService.getMine(user.userId()));
    }

    @PostMapping("/me")
    @ResponseStatus(HttpStatus.CREATED)
    public SuccessResponse<AttendanceResponse> submit(
            @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody SubmitAttendanceRequest request
    ) {
        return SuccessResponse.created(attendanceService.submit(user.userId(), request));
    }
}
