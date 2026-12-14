package com.finsight.visitor.internal.domain;

import com.finsight.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/**
 * 영상 한 건의 시간대별 방문 수. 영상(업로드)마다 따로 저장하고, 조회할 때 같은 날짜·시간대끼리는 최댓값을 쓴다.
 */
@Entity
@Table(
        name = "visitor_hourly_metrics",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_visitor_hourly_upload_date_hour",
                        columnNames = {"data_upload_id", "metric_date", "metric_hour"}
                )
        },
        // 매장별 기간 조회와 마지막 날짜 조회용
        indexes = {
                @Index(name = "idx_visitor_hourly_store_date", columnList = "store_id, metric_date")
        }
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VisitorHourlyMetric extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(name = "data_upload_id", nullable = false)
    private Long dataUploadId;

    @Column(name = "metric_date", nullable = false)
    private LocalDate metricDate;

    // 0~23
    @Column(name = "metric_hour", nullable = false)
    private Integer metricHour;

    @Column(name = "visitor_count", nullable = false)
    private Integer visitorCount;

    public static VisitorHourlyMetric create(
            Long storeId,
            Long dataUploadId,
            LocalDate metricDate,
            Integer metricHour,
            Integer visitorCount
    ) {
        VisitorHourlyMetric metric = new VisitorHourlyMetric();
        metric.storeId = storeId;
        metric.dataUploadId = dataUploadId;
        metric.metricDate = metricDate;
        metric.metricHour = metricHour;
        metric.visitorCount = visitorCount;
        return metric;
    }
}
