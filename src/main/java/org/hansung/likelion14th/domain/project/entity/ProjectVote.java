package org.hansung.likelion14th.domain.project.entity;

import org.hansung.likelion14th.domain.member.entity.MemberRole;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hansung.likelion14th.global.entity.BaseEntity;
import org.hansung.likelion14th.domain.common.DomainChecks;
import org.hansung.likelion14th.domain.member.entity.Member;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "project_votes", uniqueConstraints = {
    @UniqueConstraint(name = "uk_project_vote_voter", columnNames = {"voter_member_id"})
})
public class ProjectVote extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "voter_member_id", nullable = false)
    private Long voterId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "voter_member_id", referencedColumnName = "id", insertable = false, updatable = false)
    private Member voter;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", referencedColumnName = "id", insertable = false, updatable = false)
    private Project project;

    @Column(name = "submitted_at", nullable = false)
    private LocalDateTime submittedAt;

    public static ProjectVote create(Member voter, Project project, LocalDateTime submittedAt) {
        if (voter.getRole() != MemberRole.OB)
            throw new IllegalArgumentException("OB만 프로젝트 투표를 제출할 수 있습니다.");
        ProjectVote vote = new ProjectVote();
        vote.voterId = DomainChecks.persisted(voter.getId());
        vote.voter = voter;
        vote.projectId = DomainChecks.persisted(project.getId());
        vote.project = project;
        vote.submittedAt = Objects.requireNonNull(submittedAt);
        return vote;
    }
}
