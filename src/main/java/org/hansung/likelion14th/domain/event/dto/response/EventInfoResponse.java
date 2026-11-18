package org.hansung.likelion14th.domain.event.dto.response;

import java.time.LocalDateTime;
import org.hansung.likelion14th.domain.event.config.EventInfoProperties;

public record EventInfoResponse(
        String title,
        LocalDateTime startsAt,
        String location,
        int fee,
        String bankName,
        String accountNumber
) {
    public static EventInfoResponse from(EventInfoProperties properties) {
        return new EventInfoResponse(properties.title(), properties.startsAt(),
                properties.location() == null || properties.location().isBlank() ? null : properties.location(),
                properties.fee(), properties.bankName(), properties.accountNumber());
    }
}
