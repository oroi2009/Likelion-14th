package org.hansung.likelion14th.domain.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ExchangeRequest(
        @NotBlank @Size(max = 100) String code
) {}
