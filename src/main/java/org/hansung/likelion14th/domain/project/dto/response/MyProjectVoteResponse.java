package org.hansung.likelion14th.domain.project.dto.response;

public record MyProjectVoteResponse(boolean submitted, ProjectSummaryResponse project) {
    public static MyProjectVoteResponse notSubmitted() {
        return new MyProjectVoteResponse(false, null);
    }

    public static MyProjectVoteResponse of(ProjectSummaryResponse project) {
        return new MyProjectVoteResponse(true, project);
    }
}
