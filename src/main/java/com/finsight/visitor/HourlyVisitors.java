package com.finsight.visitor;

import java.time.LocalDate;

/**
 * 한 날짜·시간대의 방문 수. 같은 시간대를 찍은 영상이 여러 건이면 합친 값이다.
 *
 * @param hour 0~23시
 */
public record HourlyVisitors(
        LocalDate date,
        int hour,
        int visitorCount
) {
}
