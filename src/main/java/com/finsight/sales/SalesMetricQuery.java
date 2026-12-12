package com.finsight.sales;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 다른 모듈이 매출 데이터를 읽을 때 쓰는 공개 API.
 */
public interface SalesMetricQuery {

    /**
     * 매장의 일자별 매출을 날짜 오름차순으로 돌려준다.
     */
    List<DailySales> findAllByStoreId(Long storeId);

    /**
     * 기간(from~to, 양 끝 포함) 안의 시간대별 매출을 날짜·시간대 오름차순으로 돌려준다.
     * 시간대별 CSV로 올린 날짜만 들어 있다 (일자별 CSV만 올린 날짜는 비어 있다).
     */
    List<HourlySales> findHourlyByStoreId(Long storeId, LocalDate from, LocalDate to);

    /**
     * 시간대별 매출이 있는 마지막 날짜. 시간대별 CSV를 올린 적이 없으면 비어 있다.
     */
    Optional<LocalDate> findLatestHourlyDate(Long storeId);
}
