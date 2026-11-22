package org.hansung.likelion14th.domain.project.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.member.entity.Member;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.project.dto.response.MyProjectVoteResponse;
import org.hansung.likelion14th.domain.project.dto.response.ProjectSummaryResponse;
import org.hansung.likelion14th.domain.member.repository.MemberRepository;
import org.hansung.likelion14th.domain.project.config.ProjectVotingProperties;
import org.hansung.likelion14th.domain.project.dto.request.SubmitProjectVoteRequest;
import org.hansung.likelion14th.domain.project.dto.response.ProjectVoteResponse;
import org.hansung.likelion14th.domain.project.entity.ProjectVote;
import org.hansung.likelion14th.domain.project.exception.ProjectErrorCode;
import org.hansung.likelion14th.domain.project.repository.ProjectRepository;
import org.hansung.likelion14th.domain.project.repository.ProjectVoteRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.response.code.ErrorResponseCode;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProjectVoteService {
    private final MemberRepository members;
    private final ProjectRepository projects;
    private final ProjectVoteRepository votes;
    private final ProjectVotingProperties period;
    private final Clock clock;
    private final ProjectImageUrlResolver imageUrls;

    @Transactional
    public ProjectVoteResponse submit(Long userId, SubmitProjectVoteRequest request) {
        var member = requireOb(userId);
        if (votes.existsByVoterId(member.getId())) throw new BaseException(ProjectErrorCode.ALREADY_VOTED);
        var now = LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Seoul"));
        if (!period.isOpen(now)) throw new BaseException(ProjectErrorCode.VOTING_CLOSED);
        var project = projects.findById(request.projectId())
                .orElseThrow(() -> new BaseException(ProjectErrorCode.PROJECT_NOT_FOUND));
        try {
            return ProjectVoteResponse.from(votes.saveAndFlush(ProjectVote.create(member, project, now)));
        } catch (DataIntegrityViolationException exception) {
            if (isDuplicateVote(exception)) throw new BaseException(ProjectErrorCode.ALREADY_VOTED);
            throw exception;
        }
    }

    @Transactional(readOnly = true)
    public MyProjectVoteResponse getMyVote(Long userId) {
        var member = requireOb(userId);
        return votes.findSelectedProjectByVoterId(member.getId())
                .map(project -> MyProjectVoteResponse.of(
                        ProjectSummaryResponse.of(project, imageUrls.resolve(project.getObjectKey()))))
                .orElseGet(MyProjectVoteResponse::notSubmitted);
    }

    private Member requireOb(Long userId) {
        var member = members.findByUserId(userId)
                .orElseThrow(() -> new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST));
        if (member.getRole() != MemberRole.OB) throw new BaseException(ErrorResponseCode.ACCESS_DENIED_REQUEST);
        return member;
    }

    private boolean isDuplicateVote(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();
                return name != null && name.toLowerCase(Locale.ROOT).contains("uk_project_vote_voter");
            }
        }
        return false;
    }
}
