package org.hansung.likelion14th.domain.member.controller;

import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.member.dto.response.ProfileResponse;
import org.hansung.likelion14th.domain.auth.service.AuthProfileService;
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
    private final AuthProfileService profiles;

    @GetMapping("/me")
    public SuccessResponse<ProfileResponse> profile(
            @PathVariable @Positive Long eventId,
            @AuthenticationPrincipal LoginUser user
    ) {
        return SuccessResponse.ok(profiles.get(eventId, user.userId()));
    }
}
