package org.hansung.likelion14th.domain.member.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.hansung.likelion14th.domain.member.dto.request.CreateProfileRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.member.dto.response.ProfileResponse;
import org.hansung.likelion14th.domain.member.service.EventMemberService;
import org.hansung.likelion14th.global.response.SuccessResponse;
import org.hansung.likelion14th.global.security.LoginUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/events/{eventId}/members")
@RequiredArgsConstructor
public class EventMemberController {
    private final EventMemberService profiles;

    @PostMapping("/me")
    @ResponseStatus(HttpStatus.CREATED)
    public SuccessResponse<ProfileResponse> create(
            @PathVariable @Positive Long eventId,
            @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody CreateProfileRequest request
    ) {
        return SuccessResponse.created(profiles.create(eventId, user.userId(), request));
    }

    @GetMapping("/me")
    public SuccessResponse<ProfileResponse> profile(
            @PathVariable @Positive Long eventId,
            @AuthenticationPrincipal LoginUser user
    ) {
        return SuccessResponse.ok(profiles.get(eventId, user.userId()));
    }
}
