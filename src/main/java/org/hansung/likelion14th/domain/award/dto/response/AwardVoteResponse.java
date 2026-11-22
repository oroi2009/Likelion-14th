package org.hansung.likelion14th.domain.award.dto.response;

import java.time.LocalDateTime;
import org.hansung.likelion14th.domain.award.entity.Ballot;

public record AwardVoteResponse(Long ballotId, boolean submitted, LocalDateTime submittedAt) {
    public static AwardVoteResponse from(Ballot ballot) {
        return new AwardVoteResponse(ballot.getId(), true, ballot.getSubmittedAt());
    }
}
