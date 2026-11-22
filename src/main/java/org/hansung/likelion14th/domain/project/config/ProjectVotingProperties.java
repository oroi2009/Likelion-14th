package org.hansung.likelion14th.domain.project.config;

import java.time.LocalDateTime;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.project.voting")
public record ProjectVotingProperties(LocalDateTime startsAt, LocalDateTime endsAt) {
    public ProjectVotingProperties {
        if ((startsAt == null) != (endsAt == null)
                || (startsAt != null && !startsAt.isBefore(endsAt))) {
            throw new IllegalArgumentException("투표 시작·마감은 함께 설정하고 시작이 마감보다 빨라야 합니다.");
        }
    }

    public boolean isOpen(LocalDateTime now) {
        return startsAt != null && !now.isBefore(startsAt) && now.isBefore(endsAt);
    }
}
