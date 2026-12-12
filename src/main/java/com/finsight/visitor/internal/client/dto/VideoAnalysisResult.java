package com.finsight.visitor.internal.client.dto;

import com.finsight.visitor.CongestionLevel;

import java.util.List;

public record VideoAnalysisResult(
        String modelName,
        String modelVersion,
        double averageOccupancy,
        int peakOccupancy,
        int trackedObjectCount,
        double averageDwellSeconds,
        CongestionLevel congestionLevel,
        List<VisitorSegment> visitorSegments   // 시간 구간별 방문 수. 분석 서버가 주지 않으면 빈 리스트
) {
}