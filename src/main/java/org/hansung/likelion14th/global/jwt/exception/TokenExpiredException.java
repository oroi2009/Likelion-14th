package org.hansung.likelion14th.global.jwt.exception;

import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;

public class TokenExpiredException extends BaseException {
    public TokenExpiredException() {
        super(ErrorResponseCode.EXPIRED_TOKEN);
    }
}
