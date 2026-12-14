package com.finsight.visitor.internal.service;

import com.finsight.visitor.internal.client.dto.VisitorSegment;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * AI 분석의 구간별 방문 수를 실제 시각의 시간대(날짜·0~23시)별 방문 수로 묶는다.
 *
 * <p>구간 시각 = 영상 촬영 시작 시각 + 구간 시작 오프셋. 구간이 시간 경계에 걸쳐도 구간 시작 시각의 시간대로 센다.
 * 분석 서버가 구간 정보를 주지 않으면 영상 전체 방문 수를 촬영 시작 시각의 시간대로 센다.
 */
@Component
public class VisitorSegmentAggregator {

    // 한 날짜·시간대의 방문 수
    public record HourlyCount(
            LocalDate date,
            int hour,
            int visitorCount
    ) {}

    public List<HourlyCount> aggregate(
            LocalDateTime recordedAt,
            int trackedObjectCount,
            List<VisitorSegment> segments
    ) {
        List<VisitorSegment> valid = segments == null ? List.of() : segments.stream()
                .filter(s -> s.offsetSeconds() != null && s.offsetSeconds() >= 0)
                .filter(s -> s.visitorCount() != null && s.visitorCount() >= 0)
                .toList();

        if (valid.isEmpty()) {
            return List.of(new HourlyCount(recordedAt.toLocalDate(), recordedAt.getHour(), trackedObjectCount));
        }

        Map<LocalDateTime, Integer> byHour = new TreeMap<>();
        for (VisitorSegment segment : valid) {
            LocalDateTime hourStart = recordedAt.plusSeconds(segment.offsetSeconds())
                    .withMinute(0).withSecond(0).withNano(0);
            byHour.merge(hourStart, segment.visitorCount(), Integer::sum);
        }
        return byHour.entrySet().stream()
                .map(e -> new HourlyCount(e.getKey().toLocalDate(), e.getKey().getHour(), e.getValue()))
                .toList();
    }
}
