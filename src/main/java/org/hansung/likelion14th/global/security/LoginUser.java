package org.hansung.likelion14th.global.security;

import org.hansung.likelion14th.domain.member.entity.MemberRole;

/**
 * 인증된 계정과 행사 프로필. 프로필을 등록하기 전이면 memberId·role이 null이다.
 *
 * <p>인증 필터가 요청마다 한 번 채운다. 캐시를 켜면 최대 TTL(기본 60초) 전의 정보일 수 있다(ADR-0012).
 */
public record LoginUser(Long userId, Long memberId, MemberRole role) {
    public LoginUser {
        if (userId == null) throw new IllegalArgumentException("userId is required");
        if ((memberId == null) != (role == null)) throw new IllegalArgumentException("memberId and role go together");
    }

    public boolean hasProfile() {
        return memberId != null;
    }

    /** 프로필이 없으면 어떤 역할로도 false다. */
    public boolean is(MemberRole expected) {
        return expected != null && role == expected;
    }
}
