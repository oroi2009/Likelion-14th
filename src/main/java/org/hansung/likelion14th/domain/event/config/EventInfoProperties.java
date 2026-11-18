package org.hansung.likelion14th.domain.event.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.event")
public record EventInfoProperties(
        @NotBlank String title,
        @NotNull LocalDateTime startsAt,
        String location,
        @Min(0) int fee,
        @NotBlank String bankName,
        @NotBlank String accountNumber
) {}
