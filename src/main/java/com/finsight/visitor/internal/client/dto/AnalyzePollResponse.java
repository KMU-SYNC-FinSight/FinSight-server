package com.finsight.visitor.internal.client.dto;

import com.finsight.visitor.CongestionLevel;

import java.util.List;

// GET /analyze/{jobId} 응답
// PROCESSING이면 결과 필드들은 null, DONE이면 다 채워짐
// visitorSegments는 선택 항목: 분석 서버가 보내지 않으면 null (영상 전체 방문 수를 촬영 시각의 시간대로 저장)
public record AnalyzePollResponse(
        String status,              // PENDING / PROCESSING / DONE / FAILED
        String modelName,
        String modelVersion,
        Double averageOccupancy,
        Integer peakOccupancy,
        Integer trackedObjectCount,
        Double averageDwellSeconds,
        CongestionLevel congestionLevel,
        List<VisitorSegment> visitorSegments
) {
}