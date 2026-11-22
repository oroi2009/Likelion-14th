package org.hansung.likelion14th.domain.rollingpaper.service;

import java.util.Locale;
import org.hansung.likelion14th.domain.rollingpaper.dto.response.ReceivedRollingMessagesResponse;
import org.springframework.transaction.annotation.Transactional;
import java.util.Set;
import org.hansung.likelion14th.domain.member.entity.Member;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.rollingpaper.dto.request.SendRollingMessageRequest;
import org.hansung.likelion14th.domain.rollingpaper.dto.response.SendRollingMessageResponse;
import org.hansung.likelion14th.domain.rollingpaper.entity.RollingMessage;
import org.hansung.likelion14th.domain.rollingpaper.exception.RollingPaperErrorCode;
import org.hansung.likelion14th.domain.rollingpaper.repository.RollingMessageRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RollingMessageService {
    private static final Set<MemberRole> ELIGIBLE_ROLES = Set.of(MemberRole.MEMBER,
            MemberRole.STAFF, MemberRole.LEAD, MemberRole.VICE_REP, MemberRole.REP);
    private final MemberRepository members;
    private final RollingMessageRepository messages;
    private final TransactionTemplate transaction;

    public RollingMessageService(MemberRepository members, RollingMessageRepository messages,
                                 PlatformTransactionManager manager) {
        this.members = members;
        this.messages = messages;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(readOnly = true)
    public ReceivedRollingMessagesResponse getReceived(Long userId) {
        var member = requireEligibleMember(userId);
        return ReceivedRollingMessagesResponse.from(messages.findReceivedMessages(member.getId()));
    }

    public SendRollingMessageResponse send(Long userId, SendRollingMessageRequest request) {
        try {
            return transaction.execute(status -> {
                var sender = requireEligibleMember(userId);
                var existing = messages.findByRequestId(request.requestId());
                if (existing.isPresent()) return replay(existing.get(), sender, request);
                if (sender.getId().equals(request.recipientMemberId())) {
                    throw new BaseException(RollingPaperErrorCode.SELF_MESSAGE_NOT_ALLOWED);
                }
                var recipient = members.findById(request.recipientMemberId())
                        .orElseThrow(() -> new BaseException(RollingPaperErrorCode.RECIPIENT_NOT_FOUND));
                if (!ELIGIBLE_ROLES.contains(recipient.getRole())) {
                    throw new BaseException(RollingPaperErrorCode.RECIPIENT_NOT_ELIGIBLE);
                }
                var message = RollingMessage.create(sender, recipient, request.body(), request.anonymous(), request.requestId());
                return SendRollingMessageResponse.from(messages.saveAndFlush(message));
            });
        } catch (DataIntegrityViolationException exception) {
            if (!isDuplicateRequest(exception)) throw exception;
            // UNIQUE 위반으로 실패한 트랜잭션을 종료한 뒤 새 트랜잭션에서 승자의 결과를 읽는다.
            return transaction.execute(status -> {
                var sender = requireEligibleMember(userId);
                var existing = messages.findByRequestId(request.requestId()).orElseThrow(() -> exception);
                return replay(existing, sender, request);
            });
        }
    }

    private Member requireEligibleMember(Long userId) {
        var sender = members.findByUserId(userId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST));
        if (!ELIGIBLE_ROLES.contains(sender.getRole())) {
            throw new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST);
        }
        return sender;
    }

    private SendRollingMessageResponse replay(RollingMessage existing, Member sender,
                                             SendRollingMessageRequest request) {
        if (!existing.getSenderId().equals(sender.getId())
                || !existing.getRecipientId().equals(request.recipientMemberId())
                || !existing.getBody().equals(request.body().strip())
                || existing.isAnonymous() != request.anonymous()) {
            throw new BaseException(RollingPaperErrorCode.REQUEST_ID_CONFLICT);
        }
        return SendRollingMessageResponse.from(existing);
    }

    private boolean isDuplicateRequest(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return name != null && name.toLowerCase(Locale.ROOT).contains("uk_rolling_request");
            }
        }
        return false;
    }
}
