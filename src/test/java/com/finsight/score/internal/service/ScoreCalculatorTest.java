package com.finsight.score.internal.service;

import com.finsight.sales.DailySales;
import com.finsight.score.Grade;
import com.finsight.score.RiskLevel;
import com.finsight.score.internal.service.ScoreCalculator.ScoreResult;
import com.finsight.visitor.CongestionLevel;
import com.finsight.visitor.VisitorMetricSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영 점수 산식 단위 테스트. 스프링·DB 없이 돈다.
 *
 * <p>배점: 방문 안정성 25, 매출 추세 25, 매출 효율 20, 영업 지속성 15, 일별 변동성 15.
 * 데이터가 부족한 항목은 만점의 60%(중립)를 준다.
 */
class ScoreCalculatorTest {

    private static final LocalDate START = LocalDate.of(2026, 11, 1);

    private final ScoreCalculator calculator = new ScoreCalculator();

    @Test
    @DisplayName("데이터가 없으면 지속성은 0점, 나머지 항목은 중립(60%) 점수를 준다")
    void neutralScoresWhenNoData() {
        ScoreResult r = calculator.calculate(List.of(), List.of());

        assertThat(r.visitorStability()).isEqualTo(15.0);
        assertThat(r.salesTrend()).isEqualTo(15.0);
        assertThat(r.salesEfficiency()).isEqualTo(12.0);
        assertThat(r.businessContinuity()).isEqualTo(0.0);
        assertThat(r.volatility()).isEqualTo(9.0);
        assertThat(r.total()).isEqualTo(51.0);
        assertThat(r.grade()).isEqualTo(Grade.RISK);
        assertThat(r.riskLevel()).isEqualTo(RiskLevel.HIGH);
    }

    @Test
    @DisplayName("14일간 매출·방문이 일정하고 방문객당 매출이 기준 이상이면 추세(유지 60%)를 뺀 항목이 만점이다")
    void fullScoresWhenStable() {
        List<DailySales> sales = dailySales(14, 300_000);
        List<VisitorMetricSnapshot> visitors = List.of(visitor(5.0, 10), visitor(5.0, 10));

        ScoreResult r = calculator.calculate(sales, visitors);

        assertThat(r.visitorStability()).isEqualTo(25.0);
        assertThat(r.salesTrend()).isEqualTo(15.0);
        assertThat(r.salesEfficiency()).isEqualTo(20.0);
        assertThat(r.businessContinuity()).isEqualTo(15.0);
        assertThat(r.volatility()).isEqualTo(15.0);
        assertThat(r.total()).isEqualTo(90.0);
        assertThat(r.grade()).isEqualTo(Grade.VERY_STABLE);
        assertThat(r.riskLevel()).isEqualTo(RiskLevel.LOW);
    }

    @ParameterizedTest(name = "앞 절반 {0}원 → 뒤 절반 {1}원이면 추세 점수 {2}")
    @CsvSource({
            "100000, 120000, 25.0",   // +20% 이상 → 만점
            "100000, 100000, 15.0",   // 유지 → 60%
            "100000, 90000, 10.0",    // -10% → 40%
            "100000, 80000, 5.0",     // -20% → 20%
            "100000, 70000, 0.0",     // -30% 이하 → 0
    })
    @DisplayName("매출 추세는 앞 절반 평균 대비 뒤 절반 평균의 변화율로 정한다")
    void salesTrendFollowsChangeRatio(long first, long second, double expected) {
        List<DailySales> sales = List.of(
                new DailySales(START, first, 10),
                new DailySales(START.plusDays(1), second, 10)
        );

        assertThat(calculator.calculate(sales, List.of()).salesTrend()).isEqualTo(expected);
    }

    @Test
    @DisplayName("매출 변동계수가 0.5 이상이면 일별 변동성 점수는 0점이다")
    void volatilityZeroWhenCvIsHigh() {
        // 평균 100, 표준편차 100 → CV 1.0
        List<DailySales> sales = List.of(
                new DailySales(START, 0, 0),
                new DailySales(START.plusDays(1), 200, 2)
        );

        assertThat(calculator.calculate(sales, List.of()).volatility()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("영업 지속성은 매출이 있는 서로 다른 날짜 수를 14일 기준으로 비례 계산한다")
    void continuityIsProportionalToDistinctDays() {
        List<DailySales> sales = new ArrayList<>(dailySales(7, 10_000));
        sales.add(new DailySales(START, 10_000, 1)); // 같은 날짜는 한 번만 센다

        assertThat(calculator.calculate(sales, List.of()).businessContinuity()).isEqualTo(7.5);
    }

    /**
     * 등급 경계(85/70/55)를 정확히 맞추도록 방문객당 매출로 효율 점수를 조절한다.
     * 효율 점수 = 20 × (방문객당 매출 / 20,000원).
     */
    @ParameterizedTest(name = "{0}일, 일매출 {1}원, 방문 스냅샷 {2}개(총 {3}명) → 총점 {4}, {5}")
    @CsvSource({
            // 방문 안정성 25 + 추세 15 + 지속성 15 + 변동성 15 = 70, 효율 15 / 14.9
            "14, 15000, 2, 14, 85.0, VERY_STABLE",
            "14, 14900, 2, 14, 84.9, STABLE",
            // 방문 스냅샷 1개 → 안정성 중립 15. 15 + 15 + 15 + 15 = 60, 효율 10 / 9.9
            "14, 10000, 1, 14, 70.0, STABLE",
            "14, 9900, 1, 14, 69.9, CAUTION",
            // 7일 → 지속성 7.5. 15 + 15 + 7.5 + 15 = 52.5, 효율 2.5 / 2.4
            "7, 2500, 1, 7, 55.0, CAUTION",
            "7, 2400, 1, 7, 54.9, RISK",
    })
    @DisplayName("총점이 85·70·55 이상이면 각각 매우 안정·안정·주의, 미만이면 위험 등급이다")
    void gradeBoundaries(
            int days,
            long dailyAmount,
            int visitorSnapshots,
            int totalVisitors,
            double expectedTotal,
            Grade expectedGrade
    ) {
        List<VisitorMetricSnapshot> visitors = IntStream.range(0, visitorSnapshots)
                .mapToObj(i -> visitor(5.0, totalVisitors / visitorSnapshots))
                .toList();

        ScoreResult r = calculator.calculate(dailySales(days, dailyAmount), visitors);

        assertThat(r.total()).isEqualTo(expectedTotal);
        assertThat(r.grade()).isEqualTo(expectedGrade);
    }

    @ParameterizedTest
    @CsvSource({
            "VERY_STABLE, LOW",
            "STABLE, LOW",
            "CAUTION, MEDIUM",
            "RISK, HIGH",
    })
    @DisplayName("위험도는 등급에서 정해진다")
    void riskLevelFollowsGrade(Grade grade, RiskLevel expected) {
        ScoreResult r = switch (grade) {
            case VERY_STABLE -> calculator.calculate(dailySales(14, 300_000),
                    List.of(visitor(5.0, 10), visitor(5.0, 10)));
            case STABLE -> calculator.calculate(dailySales(14, 10_000), List.of(visitor(5.0, 14)));
            case CAUTION -> calculator.calculate(dailySales(7, 2_500), List.of(visitor(5.0, 7)));
            case RISK -> calculator.calculate(List.of(), List.of());
        };

        assertThat(r.grade()).isEqualTo(grade);
        assertThat(r.riskLevel()).isEqualTo(expected);
    }

    private static List<DailySales> dailySales(int days, long amount) {
        return IntStream.range(0, days)
                .mapToObj(i -> new DailySales(START.plusDays(i), amount, 10))
                .toList();
    }

    private static VisitorMetricSnapshot visitor(double averageOccupancy, int trackedObjectCount) {
        return new VisitorMetricSnapshot(
                null, null, START, averageOccupancy, 10, trackedObjectCount, 60.0, CongestionLevel.NORMAL);
    }
}
