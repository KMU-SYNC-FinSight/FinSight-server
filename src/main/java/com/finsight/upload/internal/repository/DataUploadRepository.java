package com.finsight.upload.internal.repository;

import com.finsight.upload.internal.domain.DataUpload;
import com.finsight.upload.internal.domain.ProcessingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DataUploadRepository extends JpaRepository<DataUpload, Long> {

    // 분석 시작 상태 전이용. 같은 업로드의 분석 이벤트가 동시에 처리돼도 한쪽만 시작하도록 행을 잠근다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<DataUpload> findWithLockById(Long id);

    // 처리 시간 초과 정리용: 지정 시각 이후로 상태 변화가 없는 업로드
    List<DataUpload> findByProcessingStatusAndUpdatedAtBefore(
            ProcessingStatus processingStatus,
            LocalDateTime updatedAt
    );

    // 분석 대기·진행 중인 영상 수 (동시성 제한용). 지정 시각 이후 상태 변화가 있는 것만 센다
    long countByProcessingStatusInAndUpdatedAtAfter(
            Collection<ProcessingStatus> processingStatuses,
            LocalDateTime updatedAt
    );

    long countByStoreIdAndProcessingStatusInAndUpdatedAtAfter(
            Long storeId,
            Collection<ProcessingStatus> processingStatuses,
            LocalDateTime updatedAt
    );
}
