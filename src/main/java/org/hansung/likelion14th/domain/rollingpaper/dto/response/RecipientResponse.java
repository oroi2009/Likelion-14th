package org.hansung.likelion14th.domain.rollingpaper.dto.response;

import org.hansung.likelion14th.domain.member.entity.Member;

public record RecipientResponse(Long memberId, String name, String part) {
    public static RecipientResponse from(Member member) {
        return new RecipientResponse(member.getId(), member.getDisplayName(), member.getPart().name());
    }
}
