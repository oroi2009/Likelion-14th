package org.hansung.likelion14th.domain.auth.service;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.member.dto.response.ProfileResponse;
import org.hansung.likelion14th.domain.event.repository.EventRepository;
import org.hansung.likelion14th.domain.member.repository.EventMemberRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthProfileService {
    private final EventRepository events;
    private final EventMemberRepository members;
    @Transactional(readOnly = true)
    public ProfileResponse get(Long eventId, Long userId) {
        if (!events.existsById(eventId)) throw new BaseException(ErrorResponseCode.EVENT_NOT_FOUND);
        return members.findByEventIdAndUserId(eventId, userId)
                .map(member -> new ProfileResponse(true, member.getId(), member.getRole().name()))
                .orElseGet(() -> new ProfileResponse(false, null, null));
    }
}
