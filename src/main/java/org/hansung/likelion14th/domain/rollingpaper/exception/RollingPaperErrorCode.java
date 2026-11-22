package org.hansung.likelion14th.domain.rollingpaper.exception;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.hansung.likelion14th.global.response.code.BaseResponseCode;

@Getter
@AllArgsConstructor
public enum RollingPaperErrorCode implements BaseResponseCode {
    REQUEST_ID_CONFLICT("ROLLING_409_1", 409, "이미 다른 요청에 사용된 requestId입니다."),
    SELF_MESSAGE_NOT_ALLOWED("ROLLING_400_1", 400, "본인에게는 메시지를 보낼 수 없습니다."),
    RECIPIENT_NOT_ELIGIBLE("ROLLING_403_1", 403, "14기 회원에게만 메시지를 보낼 수 있습니다."),
    RECIPIENT_NOT_FOUND("ROLLING_404_1", 404, "수신 회원을 찾을 수 없습니다.");

    private final String code;
    private final int httpStatus;
    private final String message;
}
