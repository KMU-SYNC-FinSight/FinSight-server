package com.finsight.visitor.internal.client;

import com.finsight.visitor.internal.client.dto.VideoAnalysisResult;
import com.finsight.visitor.internal.client.dto.VisitorSegment;
import com.finsight.visitor.CongestionLevel;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 입력과 관계없이 고정된 분석 결과를 돌려주는 목업 클라이언트. 당분간 {@code @Primary}로 FastAPI 클라이언트 대신 쓴다.
 *
 * <p>소형 카페 점심 피크를 찍은 2시간(7,200초) 영상, 10분 구간 12개를 가정한다. 값끼리 맞춰 두었다.
 * <ul>
 *     <li>구간별 방문 수 합계 = trackedObjectCount (72명)</li>
 *     <li>평균 재실 = 방문객 수 × 평균 체류 ÷ 영상 길이 = 72 × 912.5 ÷ 7,200 ≈ 9.1명</li>
 *     <li>최대 재실 19명은 피크 구간(10분에 12명 × 체류 약 912초 ≈ 18명)과 맞춘 값</li>
 * </ul>
 */
@Primary
@Component
public class MockVideoAnalysisClient implements VideoAnalysisClient {

    // 분석 중(PROCESSING) 상태를 프론트가 볼 수 있도록 두는 지연
    private static final long MOCK_DELAY_MS = 2500;

    private static final VideoAnalysisResult MOCK_RESULT = new VideoAnalysisResult(
            "YOLO",
            "yolo11n-mock",     // DB에 남은 지표가 목업에서 나온 것인지 구분하는 용도
            9.1,
            19,
            72,
            912.5,
            CongestionLevel.NORMAL,
            // 10분 간격 구간 12개, 30~50분에 점심 피크 (합계 72명)
            List.of(
                    new VisitorSegment(0, 3),
                    new VisitorSegment(600, 5),
                    new VisitorSegment(1200, 8),
                    new VisitorSegment(1800, 11),
                    new VisitorSegment(2400, 12),
                    new VisitorSegment(3000, 9),
                    new VisitorSegment(3600, 7),
                    new VisitorSegment(4200, 5),
                    new VisitorSegment(4800, 4),
                    new VisitorSegment(5400, 3),
                    new VisitorSegment(6000, 2),
                    new VisitorSegment(6600, 3)
            )
    );

    @Override
    public VideoAnalysisResult analyze(String storedFilePath) {
        try {
            Thread.sleep(MOCK_DELAY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return MOCK_RESULT;
    }
}
