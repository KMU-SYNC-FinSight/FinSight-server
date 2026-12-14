package com.finsight.sales.internal.domain;

import com.finsight.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/**
 * 시간대별 매출. 시간대별 CSV로 올린 경우에만 생긴다.
 * 같은 날짜의 일자별 매출(sales_metrics)은 이 날짜의 시간대 합계로 함께 갱신된다.
 */
@Entity
@Table(
        name = "sales_hourly_metrics",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_sales_hourly_store_date_hour",
                        columnNames = {"store_id", "metric_date", "metric_hour"}
                )
        }
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SalesHourlyMetric extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(name = "data_upload_id")
    private Long dataUploadId;

    @Column(name = "metric_date", nullable = false)
    private LocalDate metricDate;

    // 0~23
    @Column(name = "metric_hour", nullable = false)
    private Integer metricHour;

    @Column(name = "sales_amount", nullable = false)
    private Long salesAmount;

    @Column(name = "transaction_count", nullable = false)
    private Integer transactionCount;

    public static SalesHourlyMetric create(
            Long storeId,
            Long dataUploadId,
            LocalDate metricDate,
            Integer metricHour,
            Long salesAmount,
            Integer transactionCount
    ) {
        SalesHourlyMetric metric = new SalesHourlyMetric();
        metric.storeId = storeId;
        metric.dataUploadId = dataUploadId;
        metric.metricDate = metricDate;
        metric.metricHour = metricHour;
        metric.salesAmount = salesAmount;
        metric.transactionCount = transactionCount;
        return metric;
    }

    // 덮어쓰기(upsert)에 사용: 같은 날짜·시간대 데이터를 새 값으로 갱신
    public void update(
            Long dataUploadId,
            Long salesAmount,
            Integer transactionCount
    ) {
        this.dataUploadId = dataUploadId;
        this.salesAmount = salesAmount;
        this.transactionCount = transactionCount;
    }
}
