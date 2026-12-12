package com.finsight.report;

import com.finsight.TestIds;
import com.finsight.TestcontainersConfiguration;
import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.finsight.report.internal.dto.ReportResponse;
import com.finsight.report.internal.service.ReportService;
import com.finsight.score.Grade;
import com.finsight.score.RiskLevel;
import com.finsight.score.ScoreQuery;
import com.finsight.score.ScoreSnapshot;
import com.finsight.store.StoreQuery;
import com.finsight.store.StoreSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * report 모듈 통합 테스트. 점수에서 요약·근거 문장을 만들고 이용 안내를 항상 붙이는지 검증한다.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ReportModuleIntegrationTests {

    private static final String CLOSING_EVIDENCE =
            "온라인 플랫폼 데이터가 부족하더라도 실제 매장 운영 상태를 현장 데이터로 확인할 수 있습니다.";

    @Autowired
    ReportService reportService;

    @MockitoBean
    StoreQuery storeQuery;

    @MockitoBean
    ScoreQuery scoreQuery;

    private long userId;
    private long storeId;

    @BeforeEach
    void setUp() {
        userId = TestIds.next();
        storeId = TestIds.next();
        given(storeQuery.getOwnedStore(userId, storeId)).willReturn(new StoreSummary(storeId, "핀사이트 카페"));
    }

    @Test
    @DisplayName("점수가 아직 없으면 SCORE_NOT_READY를 던진다")
    void scoreNotReady() {
        given(scoreQuery.findByStoreId(storeId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> reportService.getReport(userId, storeId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.SCORE_NOT_READY);
    }

    @Test
    @DisplayName("항목 점수가 기준 이상이면 항목별 긍정 근거를 모두 넣고, 이용 안내를 붙인다")
    void reportWithPositiveEvidence() {
        given(scoreQuery.findByStoreId(storeId)).willReturn(Optional.of(new ScoreSnapshot(
                storeId, 78.4, Grade.STABLE, RiskLevel.LOW, 20.0, 15.0, 12.0, 9.0, 9.0, LocalDateTime.now())));

        ReportResponse report = reportService.getReport(userId, storeId);

        assertThat(report.storeId()).isEqualTo(storeId);
        assertThat(report.operationScore()).isEqualTo(78.4);
        assertThat(report.grade()).isEqualTo("STABLE");
        assertThat(report.riskLevel()).isEqualTo("LOW");
        assertThat(report.summary()).isEqualTo("최근 방문 수요와 매출 흐름이 안정적으로 유지되고 있습니다.");
        assertThat(report.evidence()).containsExactly(
                "매출 흐름이 안정적이거나 성장세를 보이고 있습니다.",
                "방문 수요 대비 매출 효율이 양호합니다.",
                "일별 매출 변동이 안정적인 범위에서 유지되고 있습니다.",
                "영업 데이터가 꾸준히 축적되어 운영 지속성이 확인됩니다.",
                CLOSING_EVIDENCE
        );
        assertThat(report.usageNotice()).contains("대출 승인이나 신용등급을 결정하는 정보가 아닌");
    }

    @Test
    @DisplayName("항목 점수가 기준 미만이면 매출 변동 근거만 남고, 위험 등급에도 이용 안내를 붙인다")
    void reportWithWeakEvidence() {
        given(scoreQuery.findByStoreId(storeId)).willReturn(Optional.of(new ScoreSnapshot(
                storeId, 40.0, Grade.RISK, RiskLevel.HIGH, 10.0, 14.9, 11.9, 8.9, 8.9, LocalDateTime.now())));

        ReportResponse report = reportService.getReport(userId, storeId);

        assertThat(report.summary()).isEqualTo("방문 수요 또는 매출 흐름에서 주의가 필요한 신호가 관찰됩니다.");
        assertThat(report.evidence()).containsExactly(
                "매출 흐름에 다소 변동이 관찰됩니다.",
                CLOSING_EVIDENCE
        );
        assertThat(report.usageNotice()).contains("대출 승인이나 신용등급을 결정하는 정보가 아닌");
    }
}
