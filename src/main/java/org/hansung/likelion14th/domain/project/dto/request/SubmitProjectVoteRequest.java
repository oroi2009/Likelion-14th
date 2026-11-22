package org.hansung.likelion14th.domain.project.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record SubmitProjectVoteRequest(@NotNull @Positive Long projectId) {}
