package org.hansung.likelion14th.domain.event.service;

import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.event.config.EventInfoProperties;
import org.hansung.likelion14th.domain.event.dto.response.EventInfoResponse;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EventService {
    private final EventInfoProperties eventInfo;
    private final MemberRepository members;

    public EventInfoResponse getEventInfo(Long userId) {
        var member = members.findByUserId(userId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST));
        if (member.getRole() != MemberRole.OB) {
            throw new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST);
        }
        return EventInfoResponse.from(eventInfo);
    }
}
