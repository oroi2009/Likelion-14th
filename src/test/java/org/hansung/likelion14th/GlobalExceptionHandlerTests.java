package org.hansung.likelion14th;

import org.hansung.likelion14th.global.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.MethodParameter;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.validation.BindException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class GlobalExceptionHandlerTests {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    // 필드 오류 없이 객체 전체 오류만 있어도 두 핸들러 모두 정상 응답한다.
    @DisplayName("객체 검증 오류를 NPE 없이 400 응답으로 반환한다")
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void objectErrorReturnsBadRequest(boolean requestBody) throws Exception {
        // given
        var errors = new BeanPropertyBindingResult(new Object(), "input");
        errors.addError(new ObjectError("input", "종료일은 시작일 이후여야 합니다."));
        var parameter = new MethodParameter(
                getClass().getDeclaredMethod("input", Object.class), 0);

        // when
        var response = requestBody
                ? handler.handleMethodArgumentNotValidException(
                        new MethodArgumentNotValidException(parameter, errors))
                : handler.handleBindException(new BindException(errors));

        // then
        assertEquals(400, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertEquals("GLOBAL_400_2", response.getBody().getCode());
        assertEquals("종료일은 시작일 이후여야 합니다.", response.getBody().getMessage());
    }

    // 검증 오류에 메시지가 없어도 응답 문구가 null이 되지 않는다.
    @DisplayName("오류 메시지가 없으면 기본 한글 메시지를 반환한다")
    @Test
    void missingMessageUsesFallback() {
        // given
        var errors = new BeanPropertyBindingResult(new Object(), "input");
        errors.addError(new ObjectError("input", null));

        // when
        var response = handler.handleBindException(new BindException(errors));

        // then
        assertEquals(400, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertEquals("입력값이 올바르지 않습니다.", response.getBody().getMessage());
    }

    private void input(Object input) {}
}
