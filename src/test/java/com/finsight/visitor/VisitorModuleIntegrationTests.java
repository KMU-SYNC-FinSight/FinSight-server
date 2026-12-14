package com.finsight.visitor;

import com.finsight.TestIds;
import com.finsight.TestcontainersConfiguration;
import com.finsight.upload.UploadTracker;
import com.finsight.upload.VideoUploadedEvent;
import com.finsight.visitor.internal.client.VideoAnalysisClient;
import com.finsight.visitor.internal.client.dto.VideoAnalysisResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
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
        given(videoAnalysisClient.analyze("videos/stored.mp4")).willReturn(new VideoAnalysisResult(
                "YOLO", "yolo11n", 4.7, 11, 38, 52.4, CongestionLevel.NORMAL));

        scenario.publish(new VideoUploadedEvent(uploadId, storeId, "videos/stored.mp4", RECORDED_AT))
                .andWaitForEventOfType(VisitorDataChangedEvent.class)
                .matching(e -> e.storeId().equals(storeId))
                .toArriveAndVerify(e -> {
                    verify(uploadTracker).markProcessing(uploadId);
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
    @DisplayName("분석이 실패하면 업로드를 FAILED로 기록하고 지표는 저장하지 않는다")
    void analysisFailureMarksUploadFailed(Scenario scenario) {
        long uploadId = TestIds.next();
        long storeId = TestIds.next();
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

    private boolean markFailedCalled(long uploadId) {
        return mockingDetails(uploadTracker).getInvocations().stream()
                .anyMatch(i -> i.getMethod().getName().equals("markFailed")
                        && i.getArgument(0).equals(uploadId));
    }
}
