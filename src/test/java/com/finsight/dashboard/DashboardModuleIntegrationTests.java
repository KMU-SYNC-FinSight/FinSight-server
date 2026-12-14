package com.finsight.dashboard;

import com.finsight.TestIds;
import com.finsight.TestcontainersConfiguration;
import com.finsight.dashboard.internal.dto.DashboardResponse;
import com.finsight.dashboard.internal.dto.HourlyDashboardResponse;
import com.finsight.dashboard.internal.service.DashboardService;
import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.finsight.sales.DailySales;
import com.finsight.sales.HourlySales;
import com.finsight.sales.SalesMetricQuery;
import com.finsight.score.Grade;
import com.finsight.score.RiskLevel;
import com.finsight.score.ScoreQuery;
import com.finsight.score.ScoreSnapshot;
import com.finsight.store.StoreQuery;
import com.finsight.store.StoreSummary;
import com.finsight.visitor.CongestionLevel;
import com.finsight.visitor.HourlyVisitors;
import com.finsight.visitor.VisitorMetricQuery;
import com.finsight.visitor.VisitorMetricSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * dashboard 모듈 통합 테스트. 자기 테이블 없이 다른 모듈의 공개 Query만 읽어 응답을 조합하는지 검증한다.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DashboardModuleIntegrationTests {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 1);

    @Autowired
    DashboardService dashboardService;

    @MockitoBean
    StoreQuery storeQuery;

    @MockitoBean
    ScoreQuery scoreQuery;

    @MockitoBean
    VisitorMetricQuery visitorMetricQuery;

    @MockitoBean
    SalesMetricQuery salesMetricQuery;

    private long userId;
    private long storeId;

    @BeforeEach
    void setUp() {
        userId = TestIds.next();
        storeId = TestIds.next();
        given(storeQuery.getOwnedStore(userId, storeId)).willReturn(new StoreSummary(storeId, "핀사이트 카페"));
    }

    @Test
    @DisplayName("점수·최신 방문 지표·매출 합계·방문객당 매출을 조합한다")
    void composesDashboard() {
        LocalDateTime calculatedAt = LocalDateTime.of(2026, 11, 3, 14, 5, 12);
        given(scoreQuery.findByStoreId(storeId)).willReturn(Optional.of(new ScoreSnapshot(
                storeId, 78.4, Grade.STABLE, RiskLevel.LOW, 20.0, 15.0, 16.0, 15.0, 12.4, calculatedAt)));
        given(visitorMetricQuery.findAllByStoreId(storeId)).willReturn(List.of(
                visitor(2L, 6.0, 40, CongestionLevel.HIGH),
                visitor(1L, 4.7, 38, CongestionLevel.NORMAL)
        ));
        given(salesMetricQuery.findAllByStoreId(storeId)).willReturn(List.of(
                new DailySales(DAY, 300_000, 30),
                new DailySales(DAY.plusDays(1), 100_000, 12)
        ));

        DashboardResponse response = dashboardService.getDashboard(userId, storeId);

        assertThat(response.storeId()).isEqualTo(storeId);
        assertThat(response.storeName()).isEqualTo("핀사이트 카페");
        assertThat(response.operationScore()).isEqualTo(78.4);
        assertThat(response.grade()).isEqualTo("STABLE");
        assertThat(response.riskLevel()).isEqualTo("LOW");
        assertThat(response.scoreCalculatedAt()).isEqualTo(calculatedAt);
        // 방문 지표는 가장 최근(id가 큰) 스냅샷
        assertThat(response.visitorMetrics()).isEqualTo(
                new DashboardResponse.VisitorMetrics(6.0, 11, 40, 52.4, CongestionLevel.HIGH));
        // 매출은 전체 합계, 방문객당 매출 = 총매출 / 최신 방문객 수 (소수 둘째 자리)
        assertThat(response.salesMetrics()).isEqualTo(
                new DashboardResponse.SalesMetrics(400_000L, 42, 10_000.0));
    }

    @Test
    @DisplayName("점수와 데이터가 아직 없으면 해당 필드를 null로 응답한다")
    void nullFieldsWhenNothingYet() {
        given(scoreQuery.findByStoreId(storeId)).willReturn(Optional.empty());
        given(visitorMetricQuery.findAllByStoreId(storeId)).willReturn(List.of());
        given(salesMetricQuery.findAllByStoreId(storeId)).willReturn(List.of());

        DashboardResponse response = dashboardService.getDashboard(userId, storeId);

        assertThat(response.storeName()).isEqualTo("핀사이트 카페");
        assertThat(response.operationScore()).isNull();
        assertThat(response.grade()).isNull();
        assertThat(response.riskLevel()).isNull();
        assertThat(response.scoreCalculatedAt()).isNull();
        assertThat(response.visitorMetrics()).isNull();
        assertThat(response.salesMetrics()).isNull();
    }

    @Test
    @DisplayName("방문 지표가 없으면 방문객당 매출은 null이다")
    void salesPerVisitorNullWithoutVisitors() {
        given(scoreQuery.findByStoreId(storeId)).willReturn(Optional.empty());
        given(visitorMetricQuery.findAllByStoreId(storeId)).willReturn(List.of());
        given(salesMetricQuery.findAllByStoreId(storeId)).willReturn(List.of(new DailySales(DAY, 300_000, 30)));

        DashboardResponse response = dashboardService.getDashboard(userId, storeId);

        assertThat(response.salesMetrics()).isEqualTo(new DashboardResponse.SalesMetrics(300_000L, 30, null));
    }

    @Test
    @DisplayName("본인 매장이 아니면 STORE_NOT_FOUND를 던진다")
    void notOwnedStoreIsRejected() {
        long otherUserId = TestIds.next();
        given(storeQuery.getOwnedStore(otherUserId, storeId))
                .willThrow(new BusinessException(ErrorCode.STORE_NOT_FOUND));

        assertThatThrownBy(() -> dashboardService.getDashboard(otherUserId, storeId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.STORE_NOT_FOUND);
    }

    @Test
    @DisplayName("시간대별 조회는 24개 시간대를 기간 합계로 채우고, 방문객당 매출은 매출·방문이 둘 다 있는 날짜만으로 계산한다")
    void composesHourlyDashboard() {
        LocalDate from = DAY;
        LocalDate to = DAY.plusDays(6);
        given(salesMetricQuery.findHourlyByStoreId(storeId, from, to)).willReturn(List.of(
                new HourlySales(DAY, 12, 100_000, 10),
                new HourlySales(DAY.plusDays(1), 12, 300_000, 25),
                new HourlySales(DAY, 13, 50_000, 5)
        ));
        given(visitorMetricQuery.findHourlyByStoreId(storeId, from, to)).willReturn(List.of(
                new HourlyVisitors(DAY, 12, 20),          // 매출도 있는 날짜
                new HourlyVisitors(DAY.plusDays(2), 12, 30), // 매출이 없는 날짜 → 방문객당 매출에서 뺀다
                new HourlyVisitors(DAY, 18, 8)            // 매출이 없는 시간대
        ));

        HourlyDashboardResponse response = dashboardService.getHourlyDashboard(userId, storeId, from, to);

        assertThat(response.from()).isEqualTo(from);
        assertThat(response.to()).isEqualTo(to);
        assertThat(response.hours()).hasSize(24);
        assertThat(response.hours().get(12)).isEqualTo(
                new HourlyDashboardResponse.HourlyMetrics(12, 400_000L, 35, 50, 5_000.0));
        assertThat(response.hours().get(13)).isEqualTo(
                new HourlyDashboardResponse.HourlyMetrics(13, 50_000L, 5, null, null));
        assertThat(response.hours().get(18)).isEqualTo(
                new HourlyDashboardResponse.HourlyMetrics(18, null, null, 8, null));
        assertThat(response.hours().get(0)).isEqualTo(
                new HourlyDashboardResponse.HourlyMetrics(0, null, null, null, null));
    }

    @Test
    @DisplayName("기간을 비우면 시간대별 매출·방문 중 더 늦은 날짜까지 7일을 조회한다")
    void hourlyDashboardDefaultsToLatestDataDate() {
        given(salesMetricQuery.findLatestHourlyDate(storeId)).willReturn(Optional.of(DAY.plusDays(9)));
        given(visitorMetricQuery.findLatestHourlyDate(storeId)).willReturn(Optional.of(DAY.plusDays(4)));

        HourlyDashboardResponse response = dashboardService.getHourlyDashboard(userId, storeId, null, null);

        assertThat(response.to()).isEqualTo(DAY.plusDays(9));
        assertThat(response.from()).isEqualTo(DAY.plusDays(3));
    }

    @Test
    @DisplayName("시간대별 데이터가 없으면 오늘까지, 시작일만 주면 시작일부터 7일을 조회한다")
    void hourlyDashboardDefaultRangeFallbacks() {
        given(salesMetricQuery.findLatestHourlyDate(storeId)).willReturn(Optional.empty());
        given(visitorMetricQuery.findLatestHourlyDate(storeId)).willReturn(Optional.empty());

        HourlyDashboardResponse noData = dashboardService.getHourlyDashboard(userId, storeId, null, null);
        assertThat(noData.to()).isEqualTo(LocalDate.now());
        assertThat(noData.from()).isEqualTo(LocalDate.now().minusDays(6));

        HourlyDashboardResponse fromOnly = dashboardService.getHourlyDashboard(userId, storeId, DAY, null);
        assertThat(fromOnly.from()).isEqualTo(DAY);
        assertThat(fromOnly.to()).isEqualTo(DAY.plusDays(6));
    }

    @Test
    @DisplayName("시작일이 종료일보다 늦거나 31일을 넘으면 INVALID_DATE_RANGE")
    void hourlyDashboardRejectsInvalidRange() {
        assertThatThrownBy(() -> dashboardService.getHourlyDashboard(userId, storeId, DAY.plusDays(1), DAY))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.INVALID_DATE_RANGE);
        assertThatThrownBy(() -> dashboardService.getHourlyDashboard(userId, storeId, DAY, DAY.plusDays(31)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.INVALID_DATE_RANGE);

        // 31일(양 끝 포함)까지는 허용
        assertThat(dashboardService.getHourlyDashboard(userId, storeId, DAY, DAY.plusDays(30)).hours()).hasSize(24);
    }

    @Test
    @DisplayName("본인 매장이 아니면 시간대별 조회도 STORE_NOT_FOUND")
    void hourlyDashboardChecksOwnership() {
        long otherUserId = TestIds.next();
        given(storeQuery.getOwnedStore(otherUserId, storeId))
                .willThrow(new BusinessException(ErrorCode.STORE_NOT_FOUND));

        assertThatThrownBy(() -> dashboardService.getHourlyDashboard(otherUserId, storeId, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(ErrorCode.STORE_NOT_FOUND);
    }

    private static VisitorMetricSnapshot visitor(Long id, double averageOccupancy, int tracked, CongestionLevel level) {
        return new VisitorMetricSnapshot(id, id, DAY, averageOccupancy, 11, tracked, 52.4, level);
    }
}
