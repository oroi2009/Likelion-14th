package org.hansung.likelion14th.domain.project.exception;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.hansung.likelion14th.global.response.code.BaseResponseCode;

@Getter
@AllArgsConstructor
public enum ProjectErrorCode implements BaseResponseCode {
    PROJECT_NOT_FOUND("PROJECT_404_1", 404, "프로젝트를 찾을 수 없습니다."),
    IMAGE_BASE_URL_NOT_CONFIGURED("PROJECT_503_1", 503, "프로젝트 이미지 주소가 설정되지 않았습니다.");

    private final String code;
    private final int httpStatus;
    private final String message;
}
