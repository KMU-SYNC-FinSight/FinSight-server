package com.finsight.sales.internal.repository;

import com.finsight.sales.internal.domain.SalesHourlyMetric;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SalesHourlyMetricRepository extends JpaRepository<SalesHourlyMetric, Long> {

    // 덮어쓰기 판단: 이 매장에 이 날짜·시간대 데이터가 이미 있는지
    Optional<SalesHourlyMetric> findByStoreIdAndMetricDateAndMetricHour(
            Long storeId, LocalDate metricDate, Integer metricHour);

    // 일자별 합계 계산용
    List<SalesHourlyMetric> findByStoreIdAndMetricDate(Long storeId, LocalDate metricDate);

    // 기간 조회 (날짜·시간대 오름차순)
    List<SalesHourlyMetric> findByStoreIdAndMetricDateBetweenOrderByMetricDateAscMetricHourAsc(
            Long storeId, LocalDate from, LocalDate to);

    // 시간대별 매출이 있는 마지막 날짜
    Optional<SalesHourlyMetric> findFirstByStoreIdOrderByMetricDateDesc(Long storeId);

    // 일자별 CSV로 덮어쓴 날짜의 시간대 내역 삭제
    void deleteByStoreIdAndMetricDate(Long storeId, LocalDate metricDate);
}
