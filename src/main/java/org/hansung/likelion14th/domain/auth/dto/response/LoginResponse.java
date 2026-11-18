package org.hansung.likelion14th.domain.auth.dto.response;

import org.hansung.likelion14th.domain.member.dto.response.ProfileResponse;

public record LoginResponse(
        String accessToken,
        String tokenType,
        Long userId,
        boolean profileCompleted,
        Long memberId,
        String role
) {
    public static LoginResponse of(String accessToken, Long userId, ProfileResponse profile) {
        return new LoginResponse(
                accessToken,
                "Bearer",
                userId,
                profile.profileCompleted(),
                profile.memberId(),
                profile.role()
        );
    }
}
