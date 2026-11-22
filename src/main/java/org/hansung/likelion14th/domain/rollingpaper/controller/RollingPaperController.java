package org.hansung.likelion14th.domain.rollingpaper.controller;

import jakarta.validation.Valid;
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

    @GetMapping("/recipients")
    public SuccessResponse<List<RecipientResponse>> search(@AuthenticationPrincipal LoginUser user,
            @Valid @ModelAttribute SearchRecipientsRequest request) {
        return SuccessResponse.ok(recipients.search(user.userId(), request));
    }
}
