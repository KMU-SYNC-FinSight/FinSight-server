package com.finsight.upload.internal.service;

import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.finsight.upload.internal.domain.ProcessingStatus;
import com.finsight.upload.internal.repository.DataUploadRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 분석을 기다리거나 진행 중인 영상이 너무 많으면 새 영상 업로드를 거절한다.
 *
 * <p>영상 분석은 analysisExecutor 스레드를 최대 10분 붙잡는다. 대기 작업이 실행기 큐를 넘으면
 * 업로드가 커밋된 뒤에 작업이 거부되므로, 저장하기 전에 여기서 먼저 막는다.
 * 세는 시점과 저장 시점 사이에 다른 요청이 끼어들 수 있어 정확한 상한은 아니다.
 *
 * <p>상태 변화가 {@code processing-timeout}보다 오래 없는 업로드는 세지 않는다.
 * 이벤트 처리가 끝내 실패해 UPLOADED에 남은 업로드가 매장의 업로드를 계속 막지 않게 하기 위해서다.
 */
@Component
public class PendingVideoLimiter {

    private static final List<ProcessingStatus> PENDING_STATUSES =
            List.of(ProcessingStatus.UPLOADED, ProcessingStatus.PROCESSING);

    private final DataUploadRepository dataUploadRepository;
    private final int maxPendingVideos;
    private final int maxPendingVideosPerStore;
    private final Duration processingTimeout;

    public PendingVideoLimiter(
            DataUploadRepository dataUploadRepository,
            @Value("${file.upload.max-pending-videos}") int maxPendingVideos,
            @Value("${file.upload.max-pending-videos-per-store}") int maxPendingVideosPerStore,
            @Value("${file.upload.processing-timeout}") Duration processingTimeout
    ) {
        this.dataUploadRepository = dataUploadRepository;
        this.maxPendingVideos = maxPendingVideos;
        this.maxPendingVideosPerStore = maxPendingVideosPerStore;
        this.processingTimeout = processingTimeout;
    }

    public void checkCapacity(Long storeId) {
        LocalDateTime since = LocalDateTime.now().minus(processingTimeout);

        long pendingInStore = dataUploadRepository.countByStoreIdAndProcessingStatusInAndUpdatedAtAfter(
                storeId, PENDING_STATUSES, since);
        if (pendingInStore >= maxPendingVideosPerStore) {
            throw new BusinessException(ErrorCode.TOO_MANY_PENDING_VIDEOS);
        }

        long pendingTotal = dataUploadRepository.countByProcessingStatusInAndUpdatedAtAfter(
                PENDING_STATUSES, since);
        if (pendingTotal >= maxPendingVideos) {
            throw new BusinessException(ErrorCode.VIDEO_ANALYSIS_BUSY);
        }
    }
}
