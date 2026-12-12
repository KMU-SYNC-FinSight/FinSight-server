package com.finsight.sales;

import java.time.LocalDate;

/**
 * 한 날짜·시간대의 매출.
 *
 * @param hour 0~23시
 */
public record HourlySales(
        LocalDate date,
        int hour,
        long salesAmount,
        int transactionCount
) {
}
