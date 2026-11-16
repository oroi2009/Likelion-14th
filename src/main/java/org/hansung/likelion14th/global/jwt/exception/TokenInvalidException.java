package org.hansung.likelion14th.global.jwt.exception;

import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;

public class TokenInvalidException extends BaseException {
    public TokenInvalidException() {
        super(ErrorResponseCode.INVALID_TOKEN);
    }
}
