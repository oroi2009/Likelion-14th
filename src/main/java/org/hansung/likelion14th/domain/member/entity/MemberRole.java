package org.hansung.likelion14th.domain.member.entity;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public enum MemberRole {
    OB("이전 기수"),
    MEMBER("일반 회원"),
    STAFF("운영진"),
    LEAD("파트장"),
    VICE_REP("부대표"),
    REP("대표");

    private final String label;

    @JsonValue
    public String getLabel() {
        return label;
    }

    // 요청은 영문 코드로 받고, 응답은 한글 표시명으로 반환한다.
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static MemberRole from(String code) {
        return code == null ? null : valueOf(code);
    }
}
