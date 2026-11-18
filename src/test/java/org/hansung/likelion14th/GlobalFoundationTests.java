package org.hansung.likelion14th;

import jakarta.validation.Valid;
import org.hansung.likelion14th.domain.member.entity.Part;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.attendance.entity.Attendance;
import jakarta.validation.constraints.NotBlank;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.SuccessResponse;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@Import(GlobalFoundationTests.ProbeController.class)
class GlobalFoundationTests {
    @Autowired MockMvc mvc;

    // 성공 응답은 HTTP 200과 공통 응답 형식으로 반환한다
    @Test
    @DisplayName("성공 응답은 HTTP 200과 공통 응답 형식으로 반환한다")
    void successEnvelope() throws Exception {
        // given
        var request = get("/__test/success");

        // when
        var response = mvc.perform(request);

        // then
        response.andExpect(status().isOk())
            .andExpect(jsonPath("$.isSuccess").value(true))
            .andExpect(jsonPath("$.code").value("GLOBAL_200"))
            .andExpect(jsonPath("$.data").value("ok"));
    }
    // 비즈니스 예외는 HTTP 400과 공통 오류 코드로 반환한다
    @Test
    @DisplayName("비즈니스 예외는 HTTP 400과 공통 오류 코드로 반환한다")
    void businessExceptionEnvelope() throws Exception {
        // given
        var request = get("/__test/error");

        // when
        var response = mvc.perform(request);

        // then
        response.andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.isSuccess").value(false))
            .andExpect(jsonPath("$.code").value("GLOBAL_400_1"));
    }
    // 빈 이름 입력은 HTTP 400과 한글 검증 메시지로 반환한다
    @Test
    @DisplayName("빈 이름 입력은 HTTP 400과 한글 검증 메시지로 반환한다")
    void invalidBodyEnvelope() throws Exception {
        // given
        var request = post("/__test/validate").contentType("application/json").content("{\"name\":\"\"}");

        // when
        var response = mvc.perform(request);

        // then
        response.andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("GLOBAL_400_2"))
            .andExpect(jsonPath("$.message").value("이름을 입력해주세요."));
    }
    @Test
    @DisplayName("enum 요청의 영문 코드를 한글 응답으로 변환하고 잘못된 코드를 거절한다")
    void enumJsonContract() throws Exception {
        // given
        var request = post("/__test/enums").contentType("application/json")
                .content("{\"part\":\"BACKEND\",\"role\":\"MEMBER\",\"attendance\":\"ATTEND\"}");

        // when
        var response = mvc.perform(request);

        // then
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.part").value("백엔드"))
                .andExpect(jsonPath("$.role").value("일반 회원"))
                .andExpect(jsonPath("$.attendance").value("참석"));

        // when
        var invalidResponse = mvc.perform(post("/__test/enums").contentType("application/json")
                .content("{\"part\":\"UNKNOWN\"}"));

        // then
        invalidResponse.andExpect(status().isBadRequest());
    }

    @RestController
    static class ProbeController {
        @PostMapping("/__test/enums") EnumInput enums(@RequestBody EnumInput input) { return input; }
        @GetMapping("/__test/success") SuccessResponse<String> success() { return SuccessResponse.ok("ok"); }
        @GetMapping("/__test/error") void error() { throw new BaseException(ErrorResponseCode.BAD_REQUEST_ERROR); }
        @PostMapping("/__test/validate") void validate(@Valid @RequestBody Input input) {}
    }
    record EnumInput(Part part, MemberRole role, Attendance attendance) {}
    record Input(@NotBlank(message = "이름을 입력해주세요.") String name) {}
}
