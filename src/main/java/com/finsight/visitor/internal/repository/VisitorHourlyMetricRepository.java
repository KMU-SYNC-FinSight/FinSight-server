package com.finsight.visitor.internal.repository;

import com.finsight.visitor.internal.domain.VisitorHourlyMetric;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface VisitorHourlyMetricRepository extends JpaRepository<VisitorHourlyMetric, Long> {

    // 기간 조회. 같은 날짜·시간대의 여러 영상은 서비스에서 최댓값을 고른다
    List<VisitorHourlyMetric> findByStoreIdAndMetricDateBetween(Long storeId, LocalDate from, LocalDate to);

    // 시간대별 방문 수가 있는 마지막 날짜
    Optional<VisitorHourlyMetric> findFirstByStoreIdOrderByMetricDateDesc(Long storeId);
}
