package org.hansung.likelion14th;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.SuccessResponse;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.junit.jupiter.api.Test;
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
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(GlobalFoundationTests.ProbeController.class)
class GlobalFoundationTests {
    @Autowired MockMvc mvc;

    @Test void successEnvelope() throws Exception {
        mvc.perform(get("/__test/success"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.isSuccess").value(true))
            .andExpect(jsonPath("$.code").value("GLOBAL_200"))
            .andExpect(jsonPath("$.data").value("ok"));
    }
    @Test void businessExceptionEnvelope() throws Exception {
        mvc.perform(get("/__test/error"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.isSuccess").value(false))
            .andExpect(jsonPath("$.code").value("GLOBAL_400_1"));
    }
    @Test void invalidBodyEnvelope() throws Exception {
        mvc.perform(post("/__test/validate").contentType("application/json").content("{\"name\":\"\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("GLOBAL_400_2"));
    }
    @Test void missingEndpointEnvelope() throws Exception {
        mvc.perform(get("/__test/missing"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("GLOBAL_404"));
    }
    @RestController
    static class ProbeController {
        @GetMapping("/__test/success") SuccessResponse<String> success() { return SuccessResponse.ok("ok"); }
        @GetMapping("/__test/error") void error() { throw new BaseException(ErrorResponseCode.BAD_REQUEST_ERROR); }
        @PostMapping("/__test/validate") void validate(@Valid @RequestBody Input input) {}
    }
    record Input(@NotBlank String name) {}
}
