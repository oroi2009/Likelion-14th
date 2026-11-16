package org.hansung.likelion14th.domain.attendance.entity;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public enum Attendance {
    ATTEND("참석"),
    ABSENT("불참");

    private final String label;

    @JsonValue
    public String getLabel() {
        return label;
    }

    // 요청은 영문 코드로 받고, 응답은 한글 표시명으로 반환한다.
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static Attendance from(String code) {
        return code == null ? null : valueOf(code);
    }
}
