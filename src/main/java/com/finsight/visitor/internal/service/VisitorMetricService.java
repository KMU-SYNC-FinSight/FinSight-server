package com.finsight.visitor.internal.service;

import com.finsight.upload.UploadTracker;
import com.finsight.upload.VideoUploadedEvent;
import com.finsight.visitor.HourlyVisitors;
import com.finsight.visitor.VisitorDataChangedEvent;
import com.finsight.visitor.VisitorMetricQuery;
import com.finsight.visitor.VisitorMetricSnapshot;
import com.finsight.visitor.internal.client.dto.VideoAnalysisResult;
import com.finsight.visitor.internal.domain.VisitorHourlyMetric;
import com.finsight.visitor.internal.domain.VisitorMetric;
import com.finsight.visitor.internal.repository.VisitorHourlyMetricRepository;
import com.finsight.visitor.internal.repository.VisitorMetricRepository;
import com.finsight.visitor.internal.service.VisitorSegmentAggregator.HourlyCount;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

@Service
@RequiredArgsConstructor
public class VisitorMetricService implements VisitorMetricQuery {

    private final VisitorMetricRepository visitorMetricRepository;
    private final VisitorHourlyMetricRepository visitorHourlyMetricRepository;
    private final VisitorSegmentAggregator visitorSegmentAggregator;
    private final UploadTracker uploadTracker;
    private final ApplicationEventPublisher eventPublisher;

    // 분석 결과 저장 + 업로드 COMPLETED를 한 트랜잭션으로 커밋한다
    @Transactional
    public void saveAnalysisResult(
            VideoUploadedEvent upload,
            VideoAnalysisResult result
    ) {
        VisitorMetric metric = VisitorMetric.create(
                upload.storeId(),
                upload.uploadId(),
                upload.recordedAt().toLocalDate(),
                result.averageOccupancy(),
                result.peakOccupancy(),
                result.trackedObjectCount(),
                result.averageDwellSeconds(),
                result.congestionLevel()
        );
        visitorMetricRepository.save(metric);

        // 시간대별 방문 수 (영상 촬영 시각 기준)
        for (HourlyCount count : visitorSegmentAggregator.aggregate(
                upload.recordedAt(), result.trackedObjectCount(), result.visitorSegments())) {
            visitorHourlyMetricRepository.save(VisitorHourlyMetric.create(
                    upload.storeId(),
                    upload.uploadId(),
                    count.date(),
                    count.hour(),
                    count.visitorCount()
            ));
        }

        uploadTracker.markCompleted(upload.uploadId());

        // 커밋 후 score 모듈이 운영 점수를 다시 계산한다
        eventPublisher.publishEvent(new VisitorDataChangedEvent(upload.storeId()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<VisitorMetricSnapshot> findAllByStoreId(Long storeId) {
        return visitorMetricRepository.findByStoreIdOrderByIdAsc(storeId)
                .stream()
                .map(VisitorMetricService::toSnapshot)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<HourlyVisitors> findHourlyByStoreId(Long storeId, LocalDate from, LocalDate to) {
        // 같은 날짜·시간대를 찍은 영상이 여러 건이면 최댓값을 쓴다.
        // 매장당 카메라가 한 대라 겹치는 영상은 같은 방문객을 다시 센 것이므로, 합치면 방문객당 매출이 낮게 나온다.
        Map<LocalDateTime, Integer> byHour = new TreeMap<>();
        for (VisitorHourlyMetric metric
                : visitorHourlyMetricRepository.findByStoreIdAndMetricDateBetween(storeId, from, to)) {
            byHour.merge(metric.getMetricDate().atTime(metric.getMetricHour(), 0),
                    metric.getVisitorCount(), Integer::max);
        }
        return byHour.entrySet().stream()
                .map(e -> new HourlyVisitors(e.getKey().toLocalDate(), e.getKey().getHour(), e.getValue()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LocalDate> findLatestHourlyDate(Long storeId) {
        return visitorHourlyMetricRepository.findFirstByStoreIdOrderByMetricDateDesc(storeId)
                .map(VisitorHourlyMetric::getMetricDate);
    }

    private static VisitorMetricSnapshot toSnapshot(VisitorMetric metric) {
        return new VisitorMetricSnapshot(
                metric.getId(),
                metric.getDataUploadId(),
                metric.getMetricDate(),
                metric.getAverageOccupancy(),
                metric.getPeakOccupancy(),
                metric.getTrackedObjectCount(),
                metric.getAverageDwellSeconds(),
                metric.getCongestionLevel()
        );
    }
}
