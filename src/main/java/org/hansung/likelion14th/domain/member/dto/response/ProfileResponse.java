package org.hansung.likelion14th.domain.member.dto.response;

import org.hansung.likelion14th.domain.member.entity.EventMember;

/** role은 화면 분기에 쓰는 영문 코드. 전역 enum의 한글 직렬화 정책과 분리한다. */
public record ProfileResponse(
        boolean profileCompleted,
        Long memberId,
        String role
) {
    public static ProfileResponse from(EventMember member) {
        return new ProfileResponse(true, member.getId(), member.getRole().name());
    }

    public static ProfileResponse incomplete() {
        return new ProfileResponse(false, null, null);
    }
}
