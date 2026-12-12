package com.finsight.dashboard.internal.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "시간대별 매출·방문 대시보드 응답. 조회 기간의 같은 시간대(0~23시)끼리 합친 값이다")
public record HourlyDashboardResponse(

        @Schema(description = "매장 ID", example = "1")
        Long storeId,

        @Schema(description = "조회 시작일 (포함)", example = "2026-11-01")
        LocalDate from,

        @Schema(description = "조회 종료일 (포함)", example = "2026-11-07")
        LocalDate to,

        @Schema(description = "0시부터 23시까지 24개 시간대")
        List<HourlyMetrics> hours
) {

    @Schema(description = "한 시간대의 지표. 데이터가 없는 항목은 null")
    public record HourlyMetrics(

            @Schema(description = "시간대 (0~23시)", example = "12")
            int hour,

            @Schema(description = "매출 합계 (원). 시간대별 매출 데이터가 없으면 null", example = "420000")
            Long salesAmount,

            @Schema(description = "거래 건수 합계. 시간대별 매출 데이터가 없으면 null", example = "38")
            Integer transactionCount,

            @Schema(description = "방문객 수 합계. 영상 분석 데이터가 없으면 null", example = "52")
            Integer visitorCount,

            @Schema(
                    description = "방문객당 매출 (원). 매출과 방문 데이터가 둘 다 있는 날짜·시간대만으로 계산한다. 그런 날이 없으면 null",
                    example = "8076.92"
            )
            Double salesPerVisitor
    ) {}
}
