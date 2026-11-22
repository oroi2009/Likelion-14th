package org.hansung.likelion14th.domain.rollingpaper.dto.response;

import java.time.LocalDateTime;

public record ReceivedRollingMessageResponse(
        Long messageId, String body, boolean anonymous, String senderName, LocalDateTime sentAt
) {}
