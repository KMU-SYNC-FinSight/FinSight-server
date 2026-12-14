package com.finsight.visitor;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 다른 모듈이 방문객 지표를 읽을 때 쓰는 공개 API.
 */
public interface VisitorMetricQuery {

    /**
     * 매장의 방문객 지표를 저장된 순서(오래된 것부터)로 돌려준다.
     */
    List<VisitorMetricSnapshot> findAllByStoreId(Long storeId);

    /**
     * 기간(from~to, 양 끝 포함) 안의 시간대별 방문 수를 날짜·시간대 오름차순으로 돌려준다.
     * 같은 날짜·시간대를 찍은 영상이 여러 건이면 그중 최댓값을 쓴다(매장당 카메라 한 대 전제). 영상이 없는 시간대는 들어 있지 않다.
     */
    List<HourlyVisitors> findHourlyByStoreId(Long storeId, LocalDate from, LocalDate to);

    /**
     * 시간대별 방문 수가 있는 마지막 날짜. 분석을 마친 영상이 없으면 비어 있다.
     */
    Optional<LocalDate> findLatestHourlyDate(Long storeId);
}
