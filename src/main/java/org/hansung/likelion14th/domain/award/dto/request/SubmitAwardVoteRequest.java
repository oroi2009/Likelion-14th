package org.hansung.likelion14th.domain.award.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public record SubmitAwardVoteRequest(
        @NotNull @Size(min = 7, max = 7) List<@NotNull @Valid AwardVoteAnswerRequest> answers
) {}
