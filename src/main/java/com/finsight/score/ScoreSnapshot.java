package com.finsight.score;

import java.time.LocalDateTime;

/**
 * 매장의 현재 운영 점수와 항목별 점수.
 *
 * @param calculatedAt 마지막으로 점수를 계산한 시각. 계산 결과가 같아도 재계산할 때마다 바뀐다
 */
public record ScoreSnapshot(
        Long storeId,
        Double score,
        Grade grade,
        RiskLevel riskLevel,
        Double visitorStabilityScore,
        Double salesTrendScore,
        Double salesEfficiencyScore,
        Double businessContinuityScore,
        Double volatilityScore,
        LocalDateTime calculatedAt
) {
}
