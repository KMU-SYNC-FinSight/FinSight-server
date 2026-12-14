package com.finsight.upload.internal.service;

import com.finsight.upload.internal.domain.DataUpload;
import com.finsight.upload.internal.domain.ProcessingStatus;
import com.finsight.upload.internal.repository.DataUploadRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 분석 대기(UPLOADED)·처리 중(PROCESSING)에 멈춘 업로드를 FAILED로 정리한다.
 *
 * <p>영상 분석 도중 서버가 재시작되면 업로드가 PROCESSING으로 남는다. 분석은 UPLOADED일 때만 시작하므로
 * 이 업로드는 다시 분석되지 않는다. 마지막 상태 변화 후 {@code processing-timeout}이 지나면 실패로 기록해
 * 사용자가 결과를 알고 다시 올릴 수 있게 한다.
 *
 * <p>이벤트 처리가 끝내 실패하면 업로드가 UPLOADED로 남는다. 실행기 큐에서 차례를 기다리는 동안에도
 * UPLOADED라서, 큐 최대 대기 시간보다 긴 {@code uploaded-timeout}이 지난 것만 실패로 기록한다.
 */
@Slf4j
@Service
public class UploadTimeoutService {

    static final String TIMEOUT_MESSAGE = "영상 분석 시간이 초과되었습니다. 영상을 다시 업로드해 주세요.";

    private final DataUploadRepository dataUploadRepository;
    private final Duration processingTimeout;
    private final Duration uploadedTimeout;

    public UploadTimeoutService(
            DataUploadRepository dataUploadRepository,
            @Value("${file.upload.processing-timeout}") Duration processingTimeout,
            @Value("${file.upload.uploaded-timeout}") Duration uploadedTimeout
    ) {
        this.dataUploadRepository = dataUploadRepository;
        this.processingTimeout = processingTimeout;
        this.uploadedTimeout = uploadedTimeout;
    }

    @Scheduled(
            initialDelayString = "${file.upload.processing-timeout-check-interval}",
            fixedDelayString = "${file.upload.processing-timeout-check-interval}"
    )
    @Transactional
    public void markTimedOutUploadsFailed() {
        LocalDateTime now = LocalDateTime.now();
        markFailed(ProcessingStatus.PROCESSING, now.minus(processingTimeout));
        markFailed(ProcessingStatus.UPLOADED, now.minus(uploadedTimeout));
    }

    private void markFailed(ProcessingStatus status, LocalDateTime updatedBefore) {
        List<DataUpload> timedOut =
                dataUploadRepository.findByProcessingStatusAndUpdatedAtBefore(status, updatedBefore);

        for (DataUpload upload : timedOut) {
            upload.markFailed(TIMEOUT_MESSAGE);
            log.warn("영상 분석 시간 초과로 실패 처리: uploadId={}, storeId={}, status={}",
                    upload.getId(), upload.getStoreId(), status);
        }
    }
}
