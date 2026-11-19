package org.hansung.likelion14th.domain.auth.exception;

import static org.hansung.likelion14th.global.constant.StaticValue.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.hansung.likelion14th.global.response.code.BaseResponseCode;

@Getter
@AllArgsConstructor
public enum AuthErrorCode implements BaseResponseCode {
    INVALID_LOGIN_CODE("AUTH_401_1", UNAUTHORIZED, "로그인 코드가 유효하지 않거나 만료되었습니다. 다시 로그인해주세요.");

    private final String code;
    private final int httpStatus;
    private final String message;
}
