package org.hansung.likelion14th.domain.award.dto.response;

public record AwardVoteStatusResponse(boolean submitted) {
    public static AwardVoteStatusResponse of(boolean submitted) {
        return new AwardVoteStatusResponse(submitted);
    }
}
