package org.hansung.likelion14th.domain.rollingpaper.controller;

import jakarta.validation.Valid;
import org.hansung.likelion14th.domain.rollingpaper.dto.response.ReceivedRollingMessagesResponse;
import org.hansung.likelion14th.domain.rollingpaper.dto.request.SendRollingMessageRequest;
import org.hansung.likelion14th.domain.rollingpaper.dto.response.SendRollingMessageResponse;
import org.hansung.likelion14th.domain.rollingpaper.service.RollingMessageService;
import org.springframework.http.HttpStatus;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.rollingpaper.dto.request.SearchRecipientsRequest;
import org.hansung.likelion14th.domain.rollingpaper.dto.response.RecipientResponse;
import org.hansung.likelion14th.domain.rollingpaper.service.RollingRecipientService;
import org.hansung.likelion14th.global.response.SuccessResponse;
import org.hansung.likelion14th.global.security.LoginUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/rolling-papers")
@RequiredArgsConstructor
public class RollingPaperController {
    private final RollingRecipientService recipients;
    private final RollingMessageService messages;

    @GetMapping("/messages/me")
    public SuccessResponse<ReceivedRollingMessagesResponse> getReceived(@AuthenticationPrincipal LoginUser user) {
        return SuccessResponse.ok(messages.getReceived(user.userId()));
    }

    @PostMapping("/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public SuccessResponse<SendRollingMessageResponse> send(@AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody SendRollingMessageRequest request) {
        return SuccessResponse.created(messages.send(user.userId(), request));
    }

    @GetMapping("/recipients")
    public SuccessResponse<List<RecipientResponse>> search(@AuthenticationPrincipal LoginUser user,
            @Valid @ModelAttribute SearchRecipientsRequest request) {
        return SuccessResponse.ok(recipients.search(user.userId(), request));
    }
}
