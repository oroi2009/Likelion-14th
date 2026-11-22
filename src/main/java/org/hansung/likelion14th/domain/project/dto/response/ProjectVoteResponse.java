package org.hansung.likelion14th.domain.project.dto.response;

import java.time.LocalDateTime;
import org.hansung.likelion14th.domain.project.entity.ProjectVote;

public record ProjectVoteResponse(Long voteId, Long projectId, boolean submitted, LocalDateTime submittedAt) {
    public static ProjectVoteResponse from(ProjectVote vote) {
        return new ProjectVoteResponse(vote.getId(), vote.getProjectId(), true, vote.getSubmittedAt());
    }
}
