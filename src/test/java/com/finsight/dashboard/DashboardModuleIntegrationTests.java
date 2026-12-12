package com.finsight.dashboard;

import com.finsight.TestIds;
import com.finsight.TestcontainersConfiguration;
import com.finsight.dashboard.internal.dto.DashboardResponse;
import com.finsight.dashboard.internal.service.DashboardService;
import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.finsight.sales.DailySales;
import com.finsight.sales.SalesMetricQuery;
import com.finsight.score.Grade;
import com.finsight.score.RiskLevel;
import com.finsight.score.ScoreQuery;
import com.finsight.score.ScoreSnapshot;
import com.finsight.store.StoreQuery;
import com.finsight.store.StoreSummary;
import com.finsight.visitor.CongestionLevel;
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
        given(scoreQuery.findByStoreId(storeId)).willReturn(Optional.of(new ScoreSnapshot(
                storeId, 78.4, Grade.STABLE, RiskLevel.LOW, 20.0, 15.0, 16.0, 15.0, 12.4)));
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

    private static VisitorMetricSnapshot visitor(Long id, double averageOccupancy, int tracked, CongestionLevel level) {
        return new VisitorMetricSnapshot(id, id, DAY, averageOccupancy, 11, tracked, 52.4, level);
    }
}
