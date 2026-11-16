package org.hansung.likelion14th.domain.member.entity;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public enum Part {
    PLAN("기획"),
    DESIGN("디자인"),
    BACKEND("백엔드"),
    FRONTEND("프론트엔드");

    private final String label;

    @JsonValue
    public String getLabel() {
        return label;
    }

    // 요청은 영문 코드로 받고, 응답은 한글 표시명으로 반환한다.
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static Part from(String code) {
        return code == null ? null : valueOf(code);
    }
}
