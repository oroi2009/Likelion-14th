package org.hansung.likelion14th.domain.common;


/** 엔티티 생성 시 지킬 최소 불변조건. HTTP 오류 변환은 서비스 계층에서 담당합니다. */
public final class DomainChecks {
    private DomainChecks() {}
    public static String text(String value, int max, String field) {
        if (value == null || value.isBlank() || value.length() > max)
            throw new IllegalArgumentException(field + " 값 또는 길이가 유효하지 않습니다.");
        return value.strip();
    }
    public static Long persisted(Long id) {
        if (id == null) throw new IllegalArgumentException("연관 엔티티를 먼저 저장해야 합니다.");
        return id;
    }
    public static int nonNegative(int value) {
        if (value < 0) throw new IllegalArgumentException("음수는 허용하지 않습니다.");
        return value;
    }
}

