package com.finsight.visitor.internal.repository;

import com.finsight.visitor.internal.domain.VisitorHourlyMetric;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface VisitorHourlyMetricRepository extends JpaRepository<VisitorHourlyMetric, Long> {

    // 기간 조회. 같은 날짜·시간대의 여러 영상은 서비스에서 최댓값을 고른다
    List<VisitorHourlyMetric> findByStoreIdAndMetricDateBetween(Long storeId, LocalDate from, LocalDate to);
}
