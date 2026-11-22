package org.hansung.likelion14th.domain.rollingpaper.dto.response;

import java.util.List;

public record ReceivedRollingMessagesResponse(int count, List<ReceivedRollingMessageResponse> messages) {
    public static ReceivedRollingMessagesResponse from(List<ReceivedRollingMessageResponse> messages) {
        return new ReceivedRollingMessagesResponse(messages.size(), List.copyOf(messages));
    }
}
