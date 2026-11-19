package org.hansung.likelion14th.domain.award.dto.request;

import jakarta.validation.constraints.*;

public record AwardVoteAnswerRequest(
        @NotNull @Positive Long categoryId,
        @NotBlank @Size(max = 50) String name
) {}
