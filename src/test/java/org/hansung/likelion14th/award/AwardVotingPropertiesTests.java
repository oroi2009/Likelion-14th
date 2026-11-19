package org.hansung.likelion14th.award;

import java.time.LocalDateTime;
import org.hansung.likelion14th.domain.award.config.AwardVotingProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AwardVotingPropertiesTests {
    @DisplayName("투표 기간이 미정이면 제출을 허용하지 않는다")
    @Test
    void closesWhenUnscheduled() {
        // given
        var period = new AwardVotingProperties(null, null);
        // when
        boolean open = period.isOpen(LocalDateTime.of(2026, 12, 18, 18, 0));
        // then
        assertThat(open).isFalse();
    }

    @DisplayName("한쪽만 있거나 역전·동일 시각인 설정은 거절한다")
    @Test
    void rejectsInvalidSchedule() {
        // given
        var start = LocalDateTime.of(2026, 12, 18, 18, 0);
        // when
        var missingEnd = catchThrowable(() -> new AwardVotingProperties(start, null));
        var missingStart = catchThrowable(() -> new AwardVotingProperties(null, start));
        var equal = catchThrowable(() -> new AwardVotingProperties(start, start));
        var reverse = catchThrowable(() -> new AwardVotingProperties(start, start.minusMinutes(1)));
        // then
        assertThat(missingEnd).isInstanceOf(IllegalArgumentException.class);
        assertThat(missingStart).isInstanceOf(IllegalArgumentException.class);
        assertThat(equal).isInstanceOf(IllegalArgumentException.class);
        assertThat(reverse).isInstanceOf(IllegalArgumentException.class);
    }
}
