package org.hansung.likelion14th.domain.award.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.award.config.AwardVotingProperties;
import org.hansung.likelion14th.domain.award.dto.request.SubmitAwardVoteRequest;
import org.hansung.likelion14th.domain.award.dto.response.AwardVoteResponse;
import org.hansung.likelion14th.domain.award.entity.*;
import org.hansung.likelion14th.domain.award.exception.AwardErrorCode;
import org.hansung.likelion14th.domain.award.repository.*;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.entity.Member;
import org.hansung.likelion14th.domain.award.dto.response.AwardVoteStatusResponse;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AwardVoteService {
    private final MemberRepository members;
    private final AwardCategoryRepository categories;
    private final AwardCandidateRepository candidates;
    private final BallotRepository ballots;
    private final BallotAnswerRepository answers;
    private final AwardVotingProperties period;
    private final Clock clock;

    @Transactional(readOnly = true)
    public AwardVoteStatusResponse getStatus(Long userId) {
        var member = requireEligibleMember(userId);
        return AwardVoteStatusResponse.of(ballots.existsByVoterId(member.getId()));
    }

    @Transactional
    public AwardVoteResponse submit(Long userId, SubmitAwardVoteRequest request) {
        var member = requireEligibleMember(userId);
        // 재제출은 마감 이후에도 동일한 중복 오류로 안내한다.
        if (ballots.existsByVoterId(member.getId())) {
            throw new BaseException(AwardErrorCode.ALREADY_SUBMITTED);
        }
        var now = LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Seoul"));
        if (!period.isOpen(now)) throw new BaseException(AwardErrorCode.VOTING_CLOSED);

        var categoryList = categories.findAll();
        var candidateList = candidates.findAll();
        var candidateByName = new HashMap<String, AwardCandidate>();
        for (var candidate : candidateList) {
            if (candidateByName.put(candidate.getName(), candidate) != null) {
                throw new BaseException(AwardErrorCode.CATALOG_NOT_READY);
            }
        }
        if (categoryList.size() != 7 || candidateList.size() != 34) {
            throw new BaseException(AwardErrorCode.CATALOG_NOT_READY);
        }
        var categoryById = categoryList.stream().collect(Collectors.toMap(AwardCategory::getId, Function.identity()));
        var selectedIds = request.answers().stream().map(a -> a.categoryId()).collect(Collectors.toSet());
        if (request.answers().size() != 7 || selectedIds.size() != 7 || !selectedIds.equals(categoryById.keySet())) {
            throw new BaseException(AwardErrorCode.INVALID_CATEGORIES);
        }
        for (var answer : request.answers()) {
            if (!candidateByName.containsKey(answer.name().strip())) {
                throw new BaseException(AwardErrorCode.INVALID_CANDIDATE);
            }
        }

        var ballot = Ballot.create(member, now);
        try {
            ballots.saveAndFlush(ballot);
        } catch (DataIntegrityViolationException exception) {
            if (isDuplicateBallot(exception)) throw new BaseException(AwardErrorCode.ALREADY_SUBMITTED);
            throw exception;
        }
        var selections = request.answers().stream().map(a -> BallotAnswer.create(ballot,
                categoryById.get(a.categoryId()), candidateByName.get(a.name().strip()))).toList();
        answers.saveAllAndFlush(selections);
        return AwardVoteResponse.from(ballot);
    }

    private Member requireEligibleMember(Long userId) {
        var member = members.findByUserId(userId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST));
        if (!EnumSet.of(MemberRole.MEMBER, MemberRole.STAFF, MemberRole.LEAD,
                MemberRole.VICE_REP, MemberRole.REP).contains(member.getRole())) {
            throw new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST);
        }
        return member;
    }

    private boolean isDuplicateBallot(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return name != null && name.toLowerCase(Locale.ROOT).contains("uk_ballot_voter");
            }
        }
        return false;
    }
}
