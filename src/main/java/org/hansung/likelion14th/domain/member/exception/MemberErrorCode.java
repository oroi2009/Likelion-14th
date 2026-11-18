package org.hansung.likelion14th.domain.member.exception;

import static org.hansung.likelion14th.global.constant.StaticValue.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.hansung.likelion14th.global.response.code.BaseResponseCode;

@Getter
@AllArgsConstructor
public enum MemberErrorCode implements BaseResponseCode {
    PROFILE_ALREADY_EXISTS("MEMBER_409_1", CONFLICT, "이미 프로필이 있습니다."),
    INVALID_PROFILE_PART("MEMBER_400_1", BAD_REQUEST, "OB는 파트를 지정할 수 없으며, 14기 회원은 파트가 필수입니다.");

    private final String code;
    private final int httpStatus;
    private final String message;
}
