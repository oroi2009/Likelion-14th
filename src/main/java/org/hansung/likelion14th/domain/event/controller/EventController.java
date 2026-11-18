package org.hansung.likelion14th.domain.event.controller;

import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.event.service.EventService;
import org.hansung.likelion14th.global.security.LoginUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.hansung.likelion14th.domain.event.dto.response.EventInfoResponse;
import org.hansung.likelion14th.global.response.SuccessResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/event")
@RequiredArgsConstructor
public class EventController {
    private final EventService eventService;

    @GetMapping
    public SuccessResponse<EventInfoResponse> getEventInfo(@AuthenticationPrincipal LoginUser user) {
        return SuccessResponse.ok(eventService.getEventInfo(user.userId()));
    }
}
