package org.hansung.likelion14th.domain.award.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.award.dto.request.SubmitAwardVoteRequest;
import org.hansung.likelion14th.domain.award.dto.response.AwardVoteResponse;
import org.hansung.likelion14th.domain.award.dto.response.AwardVoteStatusResponse;
import org.hansung.likelion14th.domain.award.service.AwardVoteService;
import org.hansung.likelion14th.global.response.SuccessResponse;
import org.hansung.likelion14th.global.security.LoginUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/awards")
@RequiredArgsConstructor
public class AwardController {
    private final AwardVoteService votes;

    @GetMapping("/votes/me")
    public SuccessResponse<AwardVoteStatusResponse> getStatus(@AuthenticationPrincipal LoginUser user) {
        return SuccessResponse.ok(votes.getStatus(user.userId()));
    }

    @PostMapping("/votes/me")
    @ResponseStatus(HttpStatus.CREATED)
    public SuccessResponse<AwardVoteResponse> submit(@AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody SubmitAwardVoteRequest request) {
        return SuccessResponse.created(votes.submit(user.userId(), request));
    }
}
