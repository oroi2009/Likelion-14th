package org.hansung.likelion14th.domain.award.exception;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.hansung.likelion14th.global.response.code.BaseResponseCode;

@Getter
@AllArgsConstructor
public enum AwardErrorCode implements BaseResponseCode {
    INVALID_CATEGORIES("AWARD_400_1", 400, "모든 시상 부문을 중복 없이 선택해주세요."),
    INVALID_CANDIDATE("AWARD_400_2", 400, "등록된 후보 이름을 선택해주세요."),
    VOTING_CLOSED("AWARD_403_1", 403, "투표 가능한 시간이 아닙니다."),
    ALREADY_SUBMITTED("AWARD_409_1", 409, "이미 투표를 제출했습니다."),
    CATALOG_NOT_READY("AWARD_503_1", 503, "투표 명단이 준비되지 않았습니다.");

    private final String code;
    private final int httpStatus;
    private final String message;
}
