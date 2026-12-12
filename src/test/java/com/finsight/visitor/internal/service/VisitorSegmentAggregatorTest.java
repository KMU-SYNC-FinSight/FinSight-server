package com.finsight.visitor.internal.service;

import com.finsight.visitor.internal.client.dto.VisitorSegment;
import com.finsight.visitor.internal.service.VisitorSegmentAggregator.HourlyCount;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AI 구간별 방문 수 → 시간대별 방문 수 변환 단위 테스트. 스프링·DB 없이 돈다.
 */
class VisitorSegmentAggregatorTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);

    private final VisitorSegmentAggregator aggregator = new VisitorSegmentAggregator();

    @Test
    @DisplayName("구간 시작 시각(촬영 시각 + 오프셋)의 시간대로 묶어 합친다")
    void groupsSegmentsByStartHour() {
        List<HourlyCount> result = aggregator.aggregate(DAY.atTime(13, 40), 16, List.of(
                new VisitorSegment(0, 5),       // 13:40
                new VisitorSegment(1199, 7),    // 13:59:59
                new VisitorSegment(1200, 4)     // 14:00
        ));

        assertThat(result).containsExactly(
                new HourlyCount(DAY, 13, 12),
                new HourlyCount(DAY, 14, 4)
        );
    }

    @Test
    @DisplayName("자정을 넘는 구간은 다음 날짜의 0시로 센다")
    void segmentsAfterMidnightGoToNextDay() {
        List<HourlyCount> result = aggregator.aggregate(DAY.atTime(23, 30), 9, List.of(
                new VisitorSegment(0, 6),       // 23:30
                new VisitorSegment(1800, 3)     // 다음날 00:00
        ));

        assertThat(result).containsExactly(
                new HourlyCount(DAY, 23, 6),
                new HourlyCount(DAY.plusDays(1), 0, 3)
        );
    }

    @Test
    @DisplayName("구간 정보가 없으면 영상 전체 방문 수를 촬영 시각의 시간대로 센다")
    void fallsBackToRecordedHourWithoutSegments() {
        LocalDateTime recordedAt = DAY.atTime(9, 15);

        assertThat(aggregator.aggregate(recordedAt, 38, List.of()))
                .containsExactly(new HourlyCount(DAY, 9, 38));
        assertThat(aggregator.aggregate(recordedAt, 38, null))
                .containsExactly(new HourlyCount(DAY, 9, 38));
    }

    @Test
    @DisplayName("오프셋·방문 수가 비었거나 음수인 구간은 버린다. 남는 구간이 없으면 전체 방문 수로 센다")
    void invalidSegmentsAreIgnored() {
        List<VisitorSegment> segments = Arrays.asList(
                new VisitorSegment(null, 3),
                new VisitorSegment(-60, 3),
                new VisitorSegment(60, null),
                new VisitorSegment(60, -1),
                new VisitorSegment(120, 4)
        );

        assertThat(aggregator.aggregate(DAY.atTime(10, 0), 38, segments))
                .containsExactly(new HourlyCount(DAY, 10, 4));
        assertThat(aggregator.aggregate(DAY.atTime(10, 0), 38, List.of(new VisitorSegment(null, 3))))
                .containsExactly(new HourlyCount(DAY, 10, 38));
    }
}
