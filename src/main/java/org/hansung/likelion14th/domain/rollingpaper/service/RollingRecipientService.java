package org.hansung.likelion14th.domain.rollingpaper.service;

import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.rollingpaper.dto.request.SearchRecipientsRequest;
import org.hansung.likelion14th.domain.rollingpaper.dto.response.RecipientResponse;
import org.hansung.likelion14th.domain.rollingpaper.repository.RollingRecipientRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RollingRecipientService {
    private static final Set<MemberRole> ELIGIBLE_ROLES = Set.of(MemberRole.MEMBER,
            MemberRole.STAFF, MemberRole.LEAD, MemberRole.VICE_REP, MemberRole.REP);
    private final MemberRepository members;
    private final RollingRecipientRepository recipients;

    public List<RecipientResponse> search(Long userId, SearchRecipientsRequest request) {
        var me = members.findByUserId(userId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST));
        if (!ELIGIBLE_ROLES.contains(me.getRole())) {
            throw new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST);
        }
        String keyword = request.keyword() == null ? "" : request.keyword().strip();
        String pattern = "%" + keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return recipients.search(ELIGIBLE_ROLES, me.getId(), request.part(), pattern)
                .stream().map(RecipientResponse::from).toList();
    }
}
