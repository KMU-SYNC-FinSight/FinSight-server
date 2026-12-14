package com.finsight.score;

import com.finsight.TestIds;
import com.finsight.TestcontainersConfiguration;
import com.finsight.sales.DailySales;
import com.finsight.sales.SalesDataChangedEvent;
import com.finsight.sales.SalesMetricQuery;
import com.finsight.score.internal.repository.OperationalScoreRepository;
import com.finsight.visitor.CongestionLevel;
import com.finsight.visitor.VisitorDataChangedEvent;
import com.finsight.visitor.VisitorMetricQuery;
import com.finsight.visitor.VisitorMetricSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mockingDetails;

/**
 * score 모듈 통합 테스트. 매출·방문 이벤트를 구독해 점수를 계산·갱신하는 흐름과 이벤트 발행 기록을 검증한다.
 * 데이터를 주는 sales·visitor 모듈의 공개 Query는 mock으로 둔다.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ScoreModuleIntegrationTests {

    private static final LocalDate START = LocalDate.of(2026, 11, 1);

    @Autowired
    ScoreQuery scoreQuery;

    @Autowired
    OperationalScoreRepository operationalScoreRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    IncompleteEventPublications incompleteEventPublications;

    @MockitoBean
    SalesMetricQuery salesMetricQuery;

    @MockitoBean
    VisitorMetricQuery visitorMetricQuery;

    @Test
    @DisplayName("SalesDataChangedEvent를 받으면 점수를 계산해 저장하고 이벤트 발행 기록을 완료로 남긴다")
    void salesEventCreatesScore(Scenario scenario) {
        long storeId = TestIds.next();
        givenStableData(storeId);

        scenario.publish(new SalesDataChangedEvent(storeId))
                .andWaitForStateChange(() -> scoreQuery.findByStoreId(storeId))
                .andVerify(score -> {
                    assertThat(score).hasValueSatisfying(s -> {
                        assertThat(s.score()).isEqualTo(90.0);
                        assertThat(s.grade()).isEqualTo(Grade.VERY_STABLE);
                        assertThat(s.riskLevel()).isEqualTo(RiskLevel.LOW);
                        assertThat(s.visitorStabilityScore()).isEqualTo(25.0);
                        assertThat(s.salesTrendScore()).isEqualTo(15.0);
                        assertThat(s.salesEfficiencyScore()).isEqualTo(20.0);
                        assertThat(s.businessContinuityScore()).isEqualTo(15.0);
                        assertThat(s.volatilityScore()).isEqualTo(15.0);
                    });
                });

        await().atMost(Duration.ofSeconds(5))
                .until(() -> completedPublications(SalesDataChangedEvent.class, storeId) == 1);
    }

    @Test
    @DisplayName("VisitorDataChangedEvent를 받으면 기존 점수 행을 새 데이터로 갱신한다")
    void visitorEventUpdatesExistingScore(Scenario scenario) {
        long storeId = TestIds.next();
        givenStableData(storeId);
        scenario.publish(new SalesDataChangedEvent(storeId))
                .andWaitForStateChange(() -> scoreQuery.findByStoreId(storeId))
                .andVerify(score -> assertThat(score).map(ScoreSnapshot::score).hasValue(90.0));

        // 방문 스냅샷이 1개로 줄면 방문 안정성이 중립(15)으로 내려간다 → 80.0
        given(visitorMetricQuery.findAllByStoreId(storeId)).willReturn(List.of(visitor(5.0, 20)));

        scenario.publish(new VisitorDataChangedEvent(storeId))
                .andWaitForStateChange(() -> scoreQuery.findByStoreId(storeId)
                        .filter(s -> s.score() == 80.0))
                .andVerify(score -> {
                    assertThat(score).map(ScoreSnapshot::grade).hasValue(Grade.STABLE);
                    assertThat(scoreRowCount(storeId)).isEqualTo(1);
                });
    }

    @Test
    @DisplayName("같은 이벤트를 다시 처리해도 점수와 행 수가 그대로고, 계산 시각만 새로 바뀐다 (재처리 멱등성)")
    void reprocessingIsIdempotent(Scenario scenario) {
        long storeId = TestIds.next();
        givenStableData(storeId);
        scenario.publish(new SalesDataChangedEvent(storeId))
                .andWaitForStateChange(() -> scoreQuery.findByStoreId(storeId))
                .andVerify(score -> assertThat(score).isPresent());
        ScoreSnapshot first = scoreQuery.findByStoreId(storeId).orElseThrow();

        scenario.publish(new SalesDataChangedEvent(storeId))
                .andWaitForStateChange(() -> completedPublications(SalesDataChangedEvent.class, storeId) == 2)
                .andVerify(done -> {
                    ScoreSnapshot second = scoreQuery.findByStoreId(storeId).orElseThrow();
                    assertThat(second).usingRecursiveComparison()
                            .ignoringFields("calculatedAt")
                            .isEqualTo(first);
                    // 점수 값이 같아도 다시 계산했다는 사실은 남는다 (클라이언트가 새 점수 반영을 확인하는 기준)
                    assertThat(second.calculatedAt()).isAfter(first.calculatedAt());
                    assertThat(scoreRowCount(storeId)).isEqualTo(1);
                });
    }

    @Test
    @DisplayName("매출·방문 데이터가 모두 없으면 점수를 만들지 않는다")
    void noDataCreatesNoScore(Scenario scenario) {
        long storeId = TestIds.next();
        given(salesMetricQuery.findAllByStoreId(storeId)).willReturn(List.of());
        given(visitorMetricQuery.findAllByStoreId(storeId)).willReturn(List.of());

        scenario.publish(new SalesDataChangedEvent(storeId))
                .andWaitForStateChange(() -> completedPublications(SalesDataChangedEvent.class, storeId) == 1)
                .andVerify(done -> assertThat(scoreQuery.findByStoreId(storeId)).isEmpty());
    }

    @Test
    @DisplayName("재계산이 실패하면 예외를 삼키지 않아 이벤트 발행 기록이 미완료로 남는다")
    void failedRecalculationLeavesIncompletePublication(Scenario scenario) {
        long storeId = TestIds.next();
        given(salesMetricQuery.findAllByStoreId(storeId)).willThrow(new IllegalStateException("조회 실패"));

        scenario.publish(new SalesDataChangedEvent(storeId))
                .andWaitForStateChange(() -> salesQueryCalled(storeId))
                .andVerify(called -> {
                    // 리스너가 끝난 뒤에도 완료 처리되지 않는지 잠시 지켜본다
                    await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2))
                            .until(() -> incompletePublications(SalesDataChangedEvent.class, storeId) == 1);
                    assertThat(scoreQuery.findByStoreId(storeId)).isEmpty();
                });
    }

    @Test
    @DisplayName("실패해 미완료로 남은 이벤트를 재처리하면 점수가 만들어지고 발행 기록이 완료된다")
    void failedEventIsResubmittedAndCompleted(Scenario scenario) {
        long storeId = TestIds.next();
        SalesDataChangedEvent event = new SalesDataChangedEvent(storeId);
        // 첫 처리에서는 조회가 실패하고(예: 첫 계산이 동시에 돌아 unique 충돌), 재처리 때는 정상이다
        given(salesMetricQuery.findAllByStoreId(storeId))
                .willThrow(new IllegalStateException("조회 실패"))
                .willReturn(stableSales());
        given(visitorMetricQuery.findAllByStoreId(storeId)).willReturn(List.of(visitor(5.0, 10), visitor(5.0, 10)));

        scenario.publish(event)
                .andWaitForStateChange(() -> salesQueryCalled(storeId))
                .andVerify(called -> await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2))
                        .until(() -> incompletePublications(SalesDataChangedEvent.class, storeId) == 1));

        scenario.stimulate(() -> incompleteEventPublications.resubmitIncompletePublications(
                        p -> p.getEvent().equals(event)))
                .andWaitForStateChange(() -> scoreQuery.findByStoreId(storeId))
                .andVerify(score -> {
                    assertThat(score).map(ScoreSnapshot::score).hasValue(90.0);
                    await().atMost(Duration.ofSeconds(5))
                            .until(() -> incompletePublications(SalesDataChangedEvent.class, storeId) == 0
                                    && completedPublications(SalesDataChangedEvent.class, storeId) == 1);
                });
    }

    private void givenStableData(long storeId) {
        given(salesMetricQuery.findAllByStoreId(storeId)).willReturn(stableSales());
        given(visitorMetricQuery.findAllByStoreId(storeId)).willReturn(List.of(visitor(5.0, 10), visitor(5.0, 10)));
    }

    private static List<DailySales> stableSales() {
        return IntStream.range(0, 14)
                .mapToObj(i -> new DailySales(START.plusDays(i), 300_000, 30))
                .toList();
    }

    private static VisitorMetricSnapshot visitor(double averageOccupancy, int trackedObjectCount) {
        return new VisitorMetricSnapshot(
                null, null, START, averageOccupancy, 10, trackedObjectCount, 60.0, CongestionLevel.NORMAL);
    }

    private boolean salesQueryCalled(long storeId) {
        return mockingDetails(salesMetricQuery).getInvocations().stream()
                .anyMatch(i -> i.getArgument(0).equals(storeId));
    }

    private long scoreRowCount(long storeId) {
        return operationalScoreRepository.findAll().stream()
                .filter(s -> s.getStoreId().equals(storeId))
                .count();
    }

    private int completedPublications(Class<?> eventType, long storeId) {
        return countPublications(eventType, storeId, "COMPLETION_DATE IS NOT NULL");
    }

    private int incompletePublications(Class<?> eventType, long storeId) {
        return countPublications(eventType, storeId, "COMPLETION_DATE IS NULL");
    }

    private int countPublications(Class<?> eventType, long storeId, String completionCondition) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM EVENT_PUBLICATION WHERE EVENT_TYPE = ? AND SERIALIZED_EVENT = ? AND "
                        + completionCondition,
                Integer.class,
                eventType.getName(),
                "{\"storeId\":" + storeId + "}"
        );
        return count == null ? 0 : count;
    }
}
