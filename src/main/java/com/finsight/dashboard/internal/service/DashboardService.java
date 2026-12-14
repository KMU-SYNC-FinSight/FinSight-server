package com.finsight.dashboard.internal.service;

import com.finsight.dashboard.internal.dto.DashboardResponse;
import com.finsight.dashboard.internal.dto.HourlyDashboardResponse;
import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.finsight.sales.HourlySales;
import com.finsight.visitor.HourlyVisitors;
import com.finsight.sales.DailySales;
import com.finsight.sales.SalesMetricQuery;
import com.finsight.score.ScoreQuery;
import com.finsight.score.ScoreSnapshot;
import com.finsight.store.StoreQuery;
import com.finsight.store.StoreSummary;
import com.finsight.visitor.VisitorMetricQuery;
import com.finsight.visitor.VisitorMetricSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private static final int HOURS_PER_DAY = 24;
    private static final int DEFAULT_RANGE_DAYS = 7;
    private static final int MAX_RANGE_DAYS = 31;

    private final StoreQuery storeQuery;
    private final ScoreQuery scoreQuery;
    private final VisitorMetricQuery visitorMetricQuery;
    private final SalesMetricQuery salesMetricQuery;

    @Transactional(readOnly = true)
    public DashboardResponse getDashboard(Long userId, Long storeId) {
        // 소유권 확인
        StoreSummary store = storeQuery.getOwnedStore(userId, storeId);

        // 점수 (없을 수 있음)
        Optional<ScoreSnapshot> scoreOpt = scoreQuery.findByStoreId(storeId);

        // 방문객: 가장 최근 것 하나 (대시보드는 최신 스냅샷)
        Optional<VisitorMetricSnapshot> latestVisitor =
                visitorMetricQuery.findAllByStoreId(storeId).stream()
                        .max(Comparator.comparing(VisitorMetricSnapshot::id));

        // 매출: 전체 합계 + 최근 날짜
        List<DailySales> sales = salesMetricQuery.findAllByStoreId(storeId);

        return buildResponse(store, scoreOpt, latestVisitor, sales);
    }

    private DashboardResponse buildResponse(
            StoreSummary store,
            Optional<ScoreSnapshot> scoreOpt,
            Optional<VisitorMetricSnapshot> latestVisitor,
            List<DailySales> sales
    ) {
        // 방문객 지표
        DashboardResponse.VisitorMetrics visitorMetrics =
                latestVisitor.map(v -> new DashboardResponse.VisitorMetrics(
                        v.averageOccupancy(),
                        v.peakOccupancy(),
                        v.trackedObjectCount(),
                        v.averageDwellSeconds(),
                        v.congestionLevel()
                )).orElse(null);

        // 매출 지표: 총매출/총건수 + 방문객당 매출
        Long totalSales = sales.stream()
                .mapToLong(DailySales::salesAmount).sum();
        Integer totalTx = sales.stream()
                .mapToInt(DailySales::transactionCount).sum();

        Double salesPerVisitor = null;
        if (latestVisitor.isPresent()
                && latestVisitor.get().trackedObjectCount() != null
                && latestVisitor.get().trackedObjectCount() > 0
                && totalSales > 0) {
            salesPerVisitor = round2(
                    (double) totalSales
                            / latestVisitor.get().trackedObjectCount());
        }

        DashboardResponse.SalesMetrics salesMetrics =
                sales.isEmpty() ? null
                        : new DashboardResponse.SalesMetrics(
                        totalSales, totalTx, salesPerVisitor);

        return new DashboardResponse(
                store.storeId(),
                store.name(),
                scoreOpt.map(ScoreSnapshot::score).orElse(null),
                scoreOpt.map(s -> s.grade().name()).orElse(null),
                scoreOpt.map(s -> s.riskLevel().name()).orElse(null),
                scoreOpt.map(ScoreSnapshot::calculatedAt).orElse(null),
                visitorMetrics,
                salesMetrics
        );
    }

    /**
     * 시간대별 매출·방문을 조회 기간에 걸쳐 시간대(0~23시)끼리 합친다.
     * 종료일을 비우면 시작일 6일 뒤, 시작일도 비우면 시간대별 매출·방문 데이터가 있는 마지막 날짜(없으면 오늘)다.
     * 시작일을 비우면 종료일 6일 전이다. 지난 기간 데이터만 올린 매장도 기간을 고르지 않고 볼 수 있게 하려는 것이다.
     */
    @Transactional(readOnly = true)
    public HourlyDashboardResponse getHourlyDashboard(
            Long userId,
            Long storeId,
            LocalDate from,
            LocalDate to
    ) {
        // 소유권 확인
        StoreSummary store = storeQuery.getOwnedStore(userId, storeId);

        LocalDate end = to != null ? to
                : from != null ? from.plusDays(DEFAULT_RANGE_DAYS - 1)
                : latestHourlyDate(storeId);
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_RANGE_DAYS - 1);
        validateDateRange(start, end);

        Map<LocalDateTime, HourlySales> sales = new HashMap<>();
        for (HourlySales s : salesMetricQuery.findHourlyByStoreId(storeId, start, end)) {
            sales.put(s.date().atTime(s.hour(), 0), s);
        }
        Map<LocalDateTime, HourlyVisitors> visitors = new HashMap<>();
        for (HourlyVisitors v : visitorMetricQuery.findHourlyByStoreId(storeId, start, end)) {
            visitors.put(v.date().atTime(v.hour(), 0), v);
        }

        List<HourlyDashboardResponse.HourlyMetrics> hours = IntStream.range(0, HOURS_PER_DAY)
                .mapToObj(hour -> toHourlyMetrics(hour, sales, visitors))
                .toList();

        return new HourlyDashboardResponse(store.storeId(), start, end, hours);
    }

    private HourlyDashboardResponse.HourlyMetrics toHourlyMetrics(
            int hour,
            Map<LocalDateTime, HourlySales> sales,
            Map<LocalDateTime, HourlyVisitors> visitors
    ) {
        List<HourlySales> salesInHour = sales.values().stream()
                .filter(s -> s.hour() == hour)
                .toList();
        List<HourlyVisitors> visitorsInHour = visitors.values().stream()
                .filter(v -> v.hour() == hour)
                .toList();

        Long salesAmount = salesInHour.isEmpty() ? null
                : salesInHour.stream().mapToLong(HourlySales::salesAmount).sum();
        Integer transactionCount = salesInHour.isEmpty() ? null
                : salesInHour.stream().mapToInt(HourlySales::transactionCount).sum();
        Integer visitorCount = visitorsInHour.isEmpty() ? null
                : visitorsInHour.stream().mapToInt(HourlyVisitors::visitorCount).sum();

        // 방문객당 매출은 매출과 방문이 둘 다 있는 날짜·시간대만 쓴다.
        // 매출은 7일치, 영상은 하루치처럼 기간이 다르면 단순 합계끼리 나눈 값이 부풀려지기 때문이다.
        long matchedSales = 0;
        long matchedVisitors = 0;
        for (HourlyVisitors v : visitorsInHour) {
            HourlySales s = sales.get(v.date().atTime(hour, 0));
            if (s != null && v.visitorCount() > 0) {
                matchedSales += s.salesAmount();
                matchedVisitors += v.visitorCount();
            }
        }
        Double salesPerVisitor = matchedVisitors > 0
                ? round2((double) matchedSales / matchedVisitors)
                : null;

        return new HourlyDashboardResponse.HourlyMetrics(
                hour, salesAmount, transactionCount, visitorCount, salesPerVisitor);
    }

    // 시간대별 매출·방문 중 더 늦은 날짜. 둘 다 없으면 오늘
    private LocalDate latestHourlyDate(Long storeId) {
        return Stream.of(
                        salesMetricQuery.findLatestHourlyDate(storeId),
                        visitorMetricQuery.findLatestHourlyDate(storeId))
                .flatMap(Optional::stream)
                .max(Comparator.naturalOrder())
                .orElseGet(LocalDate::now);
    }

    private void validateDateRange(LocalDate from, LocalDate to) {
        if (from.isAfter(to)
                || ChronoUnit.DAYS.between(from, to) + 1 > MAX_RANGE_DAYS) {
            throw new BusinessException(ErrorCode.INVALID_DATE_RANGE);
        }
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}