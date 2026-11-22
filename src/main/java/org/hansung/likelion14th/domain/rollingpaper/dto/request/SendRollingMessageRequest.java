package org.hansung.likelion14th.domain.rollingpaper.dto.request;

import jakarta.validation.constraints.*;
import java.util.UUID;

public record SendRollingMessageRequest(
        @NotNull UUID requestId,
        @NotNull @Positive Long recipientMemberId,
        @NotBlank @Size(max = 500) String body,
        @NotNull Boolean anonymous
) {}
