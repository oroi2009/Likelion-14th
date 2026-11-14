package org.hansung.likelion14th;

import org.hansung.likelion14th.global.exception.GlobalExceptionHandler;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.MethodParameter;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.validation.BindException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class GlobalExceptionHandlerTests {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void objectErrorReturnsBadRequest(boolean requestBody) throws Exception {
        var errors = new BeanPropertyBindingResult(new Object(), "input");
        errors.addError(new ObjectError("input", "종료일은 시작일 이후여야 합니다."));
        assertResponse(errors, requestBody, "종료일은 시작일 이후여야 합니다.");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void fieldErrorTakesPriority(boolean requestBody) throws Exception {
        var errors = new BeanPropertyBindingResult(new Object(), "input");
        errors.addError(new ObjectError("input", "객체 검증 실패"));
        errors.addError(new FieldError("input", "name", "이름을 입력해주세요."));
        assertResponse(errors, requestBody, "이름을 입력해주세요.");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void missingMessagesUseFallback(boolean requestBody) throws Exception {
        var errors = new BeanPropertyBindingResult(new Object(), "input");
        errors.addError(new FieldError("input", "name", null));
        errors.addError(new ObjectError("input", null));
        assertResponse(errors, requestBody, "입력값이 올바르지 않습니다.");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void missingErrorsUseFallback(boolean requestBody) throws Exception {
        assertResponse(new BeanPropertyBindingResult(new Object(), "input"),
                requestBody, "입력값이 올바르지 않습니다.");
    }

    private void assertResponse(BeanPropertyBindingResult errors, boolean requestBody,
                                String expectedMessage) throws Exception {
        var parameter = new MethodParameter(
                getClass().getDeclaredMethod("input", Object.class), 0);
        var response = requestBody
                ? handler.handleMethodArgumentNotValidException(
                        new MethodArgumentNotValidException(parameter, errors))
                : handler.handleBindException(new BindException(errors));

        assertEquals(400, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertEquals("GLOBAL_400_2", response.getBody().getCode());
        assertEquals(expectedMessage, response.getBody().getMessage());
    }

    private void input(Object input) {}
}
