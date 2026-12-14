package com.finsight.dashboard.internal.dto;

import com.finsight.visitor.CongestionLevel;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "매장 운영 대시보드 응답")
public record DashboardResponse(

        @Schema(description = "매장 ID", example = "1")
        Long storeId,

        @Schema(description = "매장 이름", example = "핀사이트 카페")
        String storeName,

        @Schema(description = "운영 안정성 점수", example = "78.4")
        Double operationScore,

        @Schema(description = "등급", example = "STABLE")
        String grade,

        @Schema(description = "위험도", example = "LOW")
        String riskLevel,

        @Schema(
                description = "운영 점수를 마지막으로 계산한 시각. 점수가 없으면 null. "
                        + "점수는 업로드 뒤 비동기로 다시 계산되므로, 업로드 전 값과 달라지면 새 점수가 반영된 것이다",
                example = "2026-11-03T14:05:12"
        )
        LocalDateTime scoreCalculatedAt,

        @Schema(description = "방문객 지표")
        VisitorMetrics visitorMetrics,

        @Schema(description = "매출 지표")
        SalesMetrics salesMetrics
) {

    @Schema(description = "방문객 지표")
    public record VisitorMetrics(
            Double averageOccupancy,
            Integer peakOccupancy,
            Integer trackedObjectCount,
            Double averageDwellSeconds,
            CongestionLevel congestionLevel
    ) {}

    @Schema(description = "매출 지표")
    public record SalesMetrics(
            Long salesAmount,
            Integer transactionCount,
            Double salesPerTrackedObject
    ) {}
}