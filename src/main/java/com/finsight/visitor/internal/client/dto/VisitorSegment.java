package com.finsight.visitor.internal.client.dto;

/**
 * AI 분석 결과의 시간 구간별 방문 수.
 *
 * @param offsetSeconds 영상 시작부터 이 구간이 시작하기까지의 초
 * @param visitorCount  이 구간에 새로 잡힌 방문객 수
 */
public record VisitorSegment(
        Integer offsetSeconds,
        Integer visitorCount
) {
}
