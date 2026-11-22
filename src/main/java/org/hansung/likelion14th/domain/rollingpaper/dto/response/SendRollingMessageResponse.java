package org.hansung.likelion14th.domain.rollingpaper.dto.response;

import java.time.LocalDateTime;
import org.hansung.likelion14th.domain.rollingpaper.entity.RollingMessage;

public record SendRollingMessageResponse(Long messageId, Long recipientMemberId, boolean anonymous, LocalDateTime sentAt) {
    public static SendRollingMessageResponse from(RollingMessage message) {
        return new SendRollingMessageResponse(message.getId(), message.getRecipientId(), message.isAnonymous(), message.getCreatedAt());
    }
}
