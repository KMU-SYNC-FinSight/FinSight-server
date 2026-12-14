package com.finsight.visitor;

import com.finsight.TestIds;
import com.finsight.TestcontainersConfiguration;
import com.finsight.upload.UploadTracker;
import com.finsight.upload.VideoUploadedEvent;
import com.finsight.visitor.internal.client.FastApiVideoAnalysisClient;
import com.finsight.visitor.internal.client.VideoAnalysisClient;
import com.finsight.visitor.internal.client.dto.VideoAnalysisResult;
import com.finsight.visitor.internal.client.dto.VisitorSegment;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * visitor 모듈 통합 테스트. upload의 {@link VideoUploadedEvent}를 받아 분석하고 지표를 저장하는 흐름을 검증한다.
 * AI 분석 클라이언트와 upload 모듈({@link UploadTracker})은 mock으로 둔다.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class VisitorModuleIntegrationTests {

    private static final LocalDateTime RECORDED_AT = LocalDateTime.of(2026, 11, 3, 14, 0);

    @Autowired
    VisitorMetricQuery visitorMetricQuery;

    @MockitoBean
    UploadTracker uploadTracker;

    @MockitoBean
    VideoAnalysisClient videoAnalysisClient;

    // @Primary가 아닌 실제 AI 클라이언트. global 모듈 빈(RestClient·FileStorage)이 없는 모듈 테스트에서 생성되지 않도록 대체한다
    @MockitoBean
    FastApiVideoAnalysisClient fastApiVideoAnalysisClient;

    @Autowired
    IncompleteEventPublications incompleteEventPublications;

    @Autowired
    JdbcTemplate jdbcTemplate;

    /**
     * 영상 분석 리스너가 쓰는 실행기. 원래는 global의 AsyncConfig에 있는데, 모듈 테스트는 global 설정을 띄우지 않는다.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class AnalysisExecutorConfig {

        @Bean(name = "analysisExecutor")
        Executor analysisExecutor() {
            return new SimpleAsyncTaskExecutor("test-analysis-");
        }
    }

    @Test
    @DisplayName("분석이 성공하면 지표를 저장하고 업로드를 COMPLETED로 바꾼 뒤 VisitorDataChangedEvent를 발행한다")
    void analysisSuccessStoresMetricAndPublishesEvent(Scenario scenario) {
        long uploadId = TestIds.next();
        long storeId = TestIds.next();
        given(uploadTracker.startProcessing(uploadId)).willReturn(true);
        given(videoAnalysisClient.analyze("videos/stored.mp4")).willReturn(analysisResult());

        scenario.publish(new VideoUploadedEvent(uploadId, storeId, "videos/stored.mp4", RECORDED_AT))
                .andWaitForEventOfType(VisitorDataChangedEvent.class)
                .matching(e -> e.storeId().equals(storeId))
                .toArriveAndVerify(e -> {
                    verify(uploadTracker).startProcessing(uploadId);
                    verify(uploadTracker).markCompleted(uploadId);
                    verify(uploadTracker, never()).markFailed(eq(uploadId), anyString());

                    assertThat(visitorMetricQuery.findAllByStoreId(storeId))
                            .singleElement()
                            .satisfies(m -> {
                                assertThat(m.uploadId()).isEqualTo(uploadId);
                                // 지표 날짜는 영상 촬영 일시의 날짜
                                assertThat(m.metricDate()).isEqualTo(LocalDate.of(2026, 11, 3));
                                assertThat(m.averageOccupancy()).isEqualTo(4.7);
                                assertThat(m.peakOccupancy()).isEqualTo(11);
                                assertThat(m.trackedObjectCount()).isEqualTo(38);
                                assertThat(m.averageDwellSeconds()).isEqualTo(52.4);
                                assertThat(m.congestionLevel()).isEqualTo(CongestionLevel.NORMAL);
                            });
                });
    }

    @Test
    @DisplayName("구간별 방문 수를 촬영 시각 기준 시간대로 묶어 저장한다 (시간 경계를 넘는 구간 포함)")
    void segmentsAreStoredByHour(Scenario scenario) {
        long uploadId = TestIds.next();
        long storeId = TestIds.next();
        // 촬영 시작 2026-11-03 13:40 → 구간 시작 13:40, 13:55, 14:10
        LocalDateTime recordedAt = LocalDateTime.of(2026, 11, 3, 13, 40);
        given(uploadTracker.startProcessing(uploadId)).willReturn(true);
        given(videoAnalysisClient.analyze("videos/segments.mp4")).willReturn(analysisResult(List.of(
                new VisitorSegment(0, 5),        // 13:40 → 13시
                new VisitorSegment(900, 7),      // 13:55 → 13시
                new VisitorSegment(1800, 4)      // 14:10 → 14시
        )));

        scenario.publish(new VideoUploadedEvent(uploadId, storeId, "videos/segments.mp4", recordedAt))
                .andWaitForEventOfType(VisitorDataChangedEvent.class)
                .matching(e -> e.storeId().equals(storeId))
                .toArriveAndVerify(e -> assertThat(visitorMetricQuery.findHourlyByStoreId(
                        storeId, LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 3)))
                        .containsExactly(
                                new HourlyVisitors(LocalDate.of(2026, 11, 3), 13, 12),
                                new HourlyVisitors(LocalDate.of(2026, 11, 3), 14, 4)
                        ));
        assertThat(visitorMetricQuery.findLatestHourlyDate(storeId)).hasValue(LocalDate.of(2026, 11, 3));
    }

    @Test
    @DisplayName("구간 정보가 없으면 영상 전체 방문 수를 촬영 시각의 시간대로 저장하고, 같은 시간대 영상끼리는 최댓값으로 조회한다")
    void withoutSegmentsWholeCountGoesToRecordedHour(Scenario scenario) {
        long storeId = TestIds.next();
        long firstUpload = TestIds.next();
        long secondUpload = TestIds.next();
        given(uploadTracker.startProcessing(firstUpload)).willReturn(true);
        given(uploadTracker.startProcessing(secondUpload)).willReturn(true);
        given(videoAnalysisClient.analyze("videos/first.mp4")).willReturn(analysisResult());    // 38명
        given(videoAnalysisClient.analyze("videos/second.mp4")).willReturn(analysisResult());   // 38명

        scenario.publish(new VideoUploadedEvent(firstUpload, storeId, "videos/first.mp4", RECORDED_AT))
                .andWaitForStateChange(() -> visitorMetricQuery.findAllByStoreId(storeId).size() == 1)
                .andVerify(done -> { });
        scenario.publish(new VideoUploadedEvent(
                        secondUpload, storeId, "videos/second.mp4", RECORDED_AT.plusMinutes(30)))
                .andWaitForStateChange(() -> visitorMetricQuery.findAllByStoreId(storeId).size() == 2)
                .andVerify(done -> assertThat(visitorMetricQuery.findHourlyByStoreId(
                        storeId, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                        .containsExactly(new HourlyVisitors(LocalDate.of(2026, 11, 3), 14, 38)));
    }

    @Test
    @DisplayName("분석이 실패하면 업로드를 FAILED로 기록하고 지표는 저장하지 않는다")
    void analysisFailureMarksUploadFailed(Scenario scenario) {
        long uploadId = TestIds.next();
        long storeId = TestIds.next();
        given(uploadTracker.startProcessing(uploadId)).willReturn(true);
        given(videoAnalysisClient.analyze("videos/broken.mp4"))
                .willThrow(new IllegalStateException("AI 서버 응답 없음"));

        scenario.publish(new VideoUploadedEvent(uploadId, storeId, "videos/broken.mp4", RECORDED_AT))
                .andWaitForStateChange(() -> markFailedCalled(uploadId))
                .andVerify(called -> {
                    verify(uploadTracker).markFailed(uploadId, "영상 분석 중 오류가 발생했습니다.");
                    verify(uploadTracker, never()).markCompleted(uploadId);
                    assertThat(visitorMetricQuery.findAllByStoreId(storeId)).isEmpty();
                });
    }

    @Test
    @DisplayName("이미 처리 중이거나 끝난 업로드면 분석을 건너뛴다 (재처리돼도 중복 분석하지 않음)")
    void alreadyStartedUploadIsSkipped(Scenario scenario) {
        long uploadId = TestIds.next();
        long storeId = TestIds.next();
        given(uploadTracker.startProcessing(uploadId)).willReturn(false);

        scenario.publish(new VideoUploadedEvent(uploadId, storeId, "videos/dup.mp4", RECORDED_AT))
                .andWaitForStateChange(() -> completedPublications(uploadId) == 1)
                .andVerify(done -> {
                    verify(videoAnalysisClient, never()).analyze(anyString());
                    verify(uploadTracker, never()).markCompleted(uploadId);
                    verify(uploadTracker, never()).markFailed(eq(uploadId), anyString());
                    assertThat(visitorMetricQuery.findAllByStoreId(storeId)).isEmpty();
                });
    }

    @Test
    @DisplayName("분석 시작 전 상태 변경이 실패하면 미완료로 남고, 재처리하면 분석이 끝까지 진행된다")
    void failedStartIsResubmittedAndCompleted(Scenario scenario) {
        long uploadId = TestIds.next();
        long storeId = TestIds.next();
        VideoUploadedEvent event = new VideoUploadedEvent(uploadId, storeId, "videos/retry.mp4", RECORDED_AT);
        // 첫 처리에서는 DB 오류로 상태 변경이 실패하고, 재처리 때는 성공한다
        given(uploadTracker.startProcessing(uploadId))
                .willThrow(new IllegalStateException("DB 연결 실패"))
                .willReturn(true);
        given(videoAnalysisClient.analyze("videos/retry.mp4")).willReturn(analysisResult());

        scenario.publish(event)
                .andWaitForStateChange(() -> startProcessingCalls(uploadId) == 1)
                .andVerify(called -> {
                    // 실패를 업무 상태(FAILED)로 남기지 않고 발행 기록을 미완료로 둔다
                    await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2))
                            .until(() -> incompletePublications(uploadId) == 1);
                    verify(uploadTracker, never()).markFailed(eq(uploadId), anyString());
                });

        scenario.stimulate(() -> incompleteEventPublications.resubmitIncompletePublications(
                        p -> p.getEvent().equals(event)))
                .andWaitForEventOfType(VisitorDataChangedEvent.class)
                .matching(e -> e.storeId().equals(storeId))
                .toArriveAndVerify(e -> {
                    verify(uploadTracker).markCompleted(uploadId);
                    assertThat(visitorMetricQuery.findAllByStoreId(storeId)).hasSize(1);
                    await().atMost(Duration.ofSeconds(5))
                            .until(() -> incompletePublications(uploadId) == 0 && completedPublications(uploadId) == 1);
                });
    }

    private static VideoAnalysisResult analysisResult() {
        return analysisResult(List.of());
    }

    private static VideoAnalysisResult analysisResult(List<VisitorSegment> segments) {
        return new VideoAnalysisResult("YOLO", "yolo11n", 4.7, 11, 38, 52.4, CongestionLevel.NORMAL, segments);
    }

    private boolean markFailedCalled(long uploadId) {
        return mockingDetails(uploadTracker).getInvocations().stream()
                .anyMatch(i -> i.getMethod().getName().equals("markFailed")
                        && i.getArgument(0).equals(uploadId));
    }

    private long startProcessingCalls(long uploadId) {
        return mockingDetails(uploadTracker).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("startProcessing")
                        && i.getArgument(0).equals(uploadId))
                .count();
    }

    private int completedPublications(long uploadId) {
        return countPublications(uploadId, "COMPLETION_DATE IS NOT NULL");
    }

    private int incompletePublications(long uploadId) {
        return countPublications(uploadId, "COMPLETION_DATE IS NULL");
    }

    private int countPublications(long uploadId, String completionCondition) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM EVENT_PUBLICATION WHERE EVENT_TYPE = ? AND SERIALIZED_EVENT LIKE ? AND "
                        + completionCondition,
                Integer.class,
                VideoUploadedEvent.class.getName(),
                "{\"uploadId\":" + uploadId + ",%"
        );
        return count == null ? 0 : count;
    }
}
