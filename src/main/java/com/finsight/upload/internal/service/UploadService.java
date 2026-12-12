package com.finsight.upload.internal.service;

import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.finsight.global.ratelimit.UploadRateLimiter;
import com.finsight.global.storage.FileStorage;
import com.finsight.store.StoreQuery;
import com.finsight.store.StoreSummary;
import com.finsight.upload.VideoUploadedEvent;
import com.finsight.upload.internal.domain.DataUpload;
import com.finsight.upload.internal.dto.UploadStatusResponse;
import com.finsight.upload.internal.dto.VideoUploadResponse;
import com.finsight.upload.internal.repository.DataUploadRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

// 지금은 파일 저장과 DB 기록이 한 트랜잭션 안에 있어 고아 파일이 생길 수 있음 (트랜잭션은 DB 작업만 롤백 해주기 때문에)
@Service
@RequiredArgsConstructor
public class UploadService {

    private static final List<String> ALLOWED_VIDEO_EXTENSIONS =
            List.of("mp4", "mov", "avi", "mkv");

    private final StoreQuery storeQuery;
    private final DataUploadRepository dataUploadRepository;
    private final FileStorage fileStorage;
    private final ApplicationEventPublisher eventPublisher;
    private final PendingVideoLimiter pendingVideoLimiter;
    private final UploadRateLimiter uploadRateLimiter;

    @Value("${file.upload.max-video-size}")
    private long maxVideoSize;

    @Transactional
    public VideoUploadResponse uploadVideo(
            Long userId,
            Long storeId,
            MultipartFile file,
            LocalDateTime recordedAt

    ) {
        // 사용자별 업로드 처리율 제한 (매출 CSV 업로드와 버킷 공유)
        uploadRateLimiter.consume(userId);

        // 1. 매장 소유권 확인 (남의 매장/없는 매장이면 STORE_NOT_FOUND)
        StoreSummary store = storeQuery.getOwnedStore(userId, storeId);

        // 분석 대기·진행 중인 영상이 많으면 저장하기 전에 거절
        pendingVideoLimiter.checkCapacity(store.storeId());

        // 2. 파일 검증
        validateVideoFile(file);

        // 3. 저장
        String storedPath = fileStorage.store(file, "videos");

        // 4. 업로드 이력 기록 (상태: UPLOADED)
        DataUpload upload = DataUpload.createVideoUpload(
                store.storeId(),
                file.getOriginalFilename(),
                storedPath,
                recordedAt
        );
        DataUpload saved = dataUploadRepository.save(upload);

        // 5. 커밋 후 visitor 모듈이 이 이벤트를 받아 영상 분석을 시작한다
        eventPublisher.publishEvent(new VideoUploadedEvent(
                saved.getId(),
                saved.getStoreId(),
                saved.getStoredFilePath(),
                saved.getRecordedAt()
        ));

        return VideoUploadResponse.from(saved);
    }

    private void validateVideoFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.EMPTY_FILE);
        }

        if (file.getSize() > maxVideoSize) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE);
        }

        String extension = extractExtension(file.getOriginalFilename());
        if (!ALLOWED_VIDEO_EXTENSIONS.contains(extension)) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE);
        }
    }

    private String extractExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename
                .substring(filename.lastIndexOf('.') + 1)
                .toLowerCase(Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public UploadStatusResponse getUploadStatus(Long userId, Long uploadId) {
        DataUpload upload = dataUploadRepository.findById(uploadId)
                .orElseThrow(() ->
                        new BusinessException(ErrorCode.UPLOAD_NOT_FOUND));

        // 소유권 확인: 이 업로드가 속한 매장이 내 것인지
        if (!storeQuery.isOwnedBy(upload.getStoreId(), userId)) {
            throw new BusinessException(ErrorCode.UPLOAD_NOT_FOUND);
        }

        return UploadStatusResponse.from(upload);
    }
}