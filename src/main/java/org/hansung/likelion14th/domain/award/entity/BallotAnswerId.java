package org.hansung.likelion14th.domain.award.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.io.Serializable;

@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BallotAnswerId implements Serializable {
    @Column(name = "ballot_id", nullable = false)
    private Long ballotId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;
    public BallotAnswerId(Long ballotId, Long categoryId) {
        this.ballotId = java.util.Objects.requireNonNull(ballotId);
        this.categoryId = java.util.Objects.requireNonNull(categoryId);
    }
}
