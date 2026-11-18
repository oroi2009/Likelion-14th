package org.hansung.likelion14th.domain.auth.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.auth.dto.request.ExchangeRequest;
import org.hansung.likelion14th.domain.auth.dto.response.LoginResponse;
import org.hansung.likelion14th.domain.member.dto.response.ProfileResponse;
import org.hansung.likelion14th.domain.member.service.EventMemberService;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;
import org.hansung.likelion14th.global.jwt.exception.TokenInvalidException;
import org.hansung.likelion14th.global.oauth.LoginCodeStore;
import org.hansung.likelion14th.global.response.SuccessResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {
    private final LoginCodeStore codes;
    private final JwtTokenProvider tokens;
    private final UserRepository users;
    private final EventMemberService profiles;

    @PostMapping("/exchange")
    public SuccessResponse<LoginResponse> exchange(@Valid @RequestBody ExchangeRequest body,
            HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        Long userId = codes.consume(request.getSession(false), body.code());
        if (!users.existsById(userId)) throw new TokenInvalidException();
        ProfileResponse profile = profiles.get(body.eventId(), userId);
        String accessToken = tokens.createAccessToken(userId);
        return SuccessResponse.ok(LoginResponse.of(accessToken, userId, body.eventId(), profile));
    }
}
