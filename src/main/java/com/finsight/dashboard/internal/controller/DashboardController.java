package com.finsight.dashboard.internal.controller;

import com.finsight.dashboard.internal.dto.DashboardResponse;
import com.finsight.dashboard.internal.dto.HourlyDashboardResponse;
import com.finsight.dashboard.internal.service.DashboardService;
import com.finsight.global.security.CustomUserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@Tag(name = "Dashboard", description = "운영 대시보드 API")
@RestController
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;

    @Operation(
            summary = "매장 운영 대시보드 조회",
            description = "매장의 운영 점수, 방문객·매출 지표를 종합 조회합니다."
    )
    @GetMapping("/api/stores/{storeId}/dashboard")
    public ResponseEntity<DashboardResponse> getDashboard(
            @AuthenticationPrincipal CustomUserPrincipal principal,
            @Parameter(description = "매장 ID", example = "1")
            @PathVariable Long storeId
    ) {
        DashboardResponse response =
                dashboardService.getDashboard(principal.getUserId(), storeId);
        return ResponseEntity.ok(response);
    }

    @Operation(
            summary = "시간대별 매출·방문 조회",
            description = "조회 기간의 시간대(0~23시)별 매출, 거래 건수, 방문객 수, 방문객당 매출을 조회합니다. "
                    + "같은 시간대끼리 기간 전체를 합칩니다. 기간을 비우면 시간대별 데이터가 있는 마지막 날짜까지 7일이고, "
                    + "최대 31일까지 조회할 수 있습니다. "
                    + "본인 소유 매장만 조회할 수 있습니다."
    )
    @GetMapping("/api/stores/{storeId}/dashboard/hourly")
    public ResponseEntity<HourlyDashboardResponse> getHourlyDashboard(
            @AuthenticationPrincipal CustomUserPrincipal principal,
            @Parameter(description = "매장 ID", example = "1")
            @PathVariable Long storeId,
            @Parameter(description = "조회 시작일 (yyyy-MM-dd, 포함). 비우면 종료일 6일 전", example = "2026-11-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(
                    description = "조회 종료일 (yyyy-MM-dd, 포함). 비우면 시작일 6일 뒤, 시작일도 비우면 시간대별 데이터가 있는 마지막 날짜 (없으면 오늘)",
                    example = "2026-11-07"
            )
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        HourlyDashboardResponse response =
                dashboardService.getHourlyDashboard(principal.getUserId(), storeId, from, to);
        return ResponseEntity.ok(response);
    }
}