package com.finsight.upload;

import com.finsight.TestIds;
import com.finsight.TestcontainersConfiguration;
import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.finsight.global.ratelimit.UploadRateLimiter;
import com.finsight.global.storage.FileStorage;
import com.finsight.store.StoreQuery;
import com.finsight.store.StoreSummary;
import com.finsight.upload.internal.domain.ProcessingStatus;
import com.finsight.upload.internal.dto.UploadStatusResponse;
import com.finsight.upload.internal.dto.VideoUploadResponse;
import com.finsight.upload.internal.service.UploadService;
import com.finsight.upload.internal.service.UploadTimeoutService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.AssertablePublishedEvents;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * upload 모듈 통합 테스트. 영상 업로드와 공개 API({@link UploadTracker})의 상태 전이를 검증한다.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class UploadModuleIntegrationTests {

    private static final LocalDateTime RECORDED_AT = LocalDateTime.of(2026, 11, 3, 14, 0);

    @Autowired
    UploadService uploadService;

    @Autowired
    UploadTracker uploadTracker;

    @Autowired
    UploadTimeoutService uploadTimeoutService;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    StoreQuery storeQuery;

    @MockitoBean
    FileStorage fileStorage;

    // global 빈이라 모듈 테스트에 뜨지 않는다. 처리율 제한은 여기서 검증하지 않는다
    @MockitoBean
    UploadRateLimiter uploadRateLimiter;

    private long userId;
    private long storeId;

    @BeforeEach
    void setUp() {
        userId = TestIds.next();
        storeId = TestIds.next();
        given(storeQuery.getOwnedStore(userId, storeId)).willReturn(new StoreSummary(storeId, "핀사이트 카페"));
        given(storeQuery.isOwnedBy(storeId, userId)).willReturn(true);
        given(fileStorage.store(any(), eq("videos"))).willReturn("videos/stored.mp4");
    }

    @Test
    @DisplayName("영상을 올리면 UPLOADED로 기록하고 VideoUploadedEvent를 발행한다")
    void uploadVideoPublishesEvent(AssertablePublishedEvents events) {
        VideoUploadResponse response = uploadService.uploadVideo(userId, storeId, video("store.mp4"), RECORDED_AT);

        assertThat(response.processingStatus()).isEqualTo(ProcessingStatus.UPLOADED);
        assertThat(response.uploadType()).isEqualTo(UploadType.STORE_VIDEO);
        assertThat(events)
                .contains(VideoUploadedEvent.class)
                .matching(e -> e.equals(new VideoUploadedEvent(
                        response.uploadId(), storeId, "videos/stored.mp4", RECORDED_AT)));
    }

    @Test
    @DisplayName("허용하지 않는 확장자는 저장·이벤트 발행 없이 UNSUPPORTED_FILE_TYPE을 던진다")
    void unsupportedExtensionIsRejected(AssertablePublishedEvents events) {
        assertThatThrownBy(() -> uploadService.uploadVideo(userId, storeId, video("store.txt"), RECORDED_AT))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);

        assertThat(events.ofType(VideoUploadedEvent.class)
                .matching(VideoUploadedEvent::storeId, storeId)).isEmpty();
        verify(fileStorage, never()).store(any(), anyString());
    }

    @Test
    @DisplayName("본인 매장이 아니면 store 모듈의 STORE_NOT_FOUND가 그대로 전달된다")
    void notOwnedStoreIsRejected() {
        long otherUserId = TestIds.next();
        given(storeQuery.getOwnedStore(otherUserId, storeId))
                .willThrow(new BusinessException(ErrorCode.STORE_NOT_FOUND));

        assertThatThrownBy(() -> uploadService.uploadVideo(otherUserId, storeId, video("store.mp4"), RECORDED_AT))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.STORE_NOT_FOUND);
        verify(fileStorage, never()).store(any(), anyString());
    }

    @Test
    @DisplayName("UploadTracker로 PROCESSING → FAILED 전이와 실패 사유가 기록된다")
    void trackerRecordsFailure() {
        Long uploadId = uploadService.uploadVideo(userId, storeId, video("store.mp4"), RECORDED_AT).uploadId();

        assertThat(uploadTracker.startProcessing(uploadId)).isTrue();
        assertThat(status(uploadId).processingStatus()).isEqualTo(ProcessingStatus.PROCESSING);

        uploadTracker.markFailed(uploadId, "영상 분석 중 오류가 발생했습니다.");
        UploadStatusResponse failed = status(uploadId);
        assertThat(failed.processingStatus()).isEqualTo(ProcessingStatus.FAILED);
        assertThat(failed.errorMessage()).isEqualTo("영상 분석 중 오류가 발생했습니다.");
    }

    @Test
    @DisplayName("UploadTracker로 COMPLETED 전이가 기록된다")
    void trackerRecordsCompletion() {
        Long uploadId = uploadService.uploadVideo(userId, storeId, video("store.mp4"), RECORDED_AT).uploadId();

        uploadTracker.startProcessing(uploadId);
        uploadTracker.markCompleted(uploadId);

        assertThat(status(uploadId).processingStatus()).isEqualTo(ProcessingStatus.COMPLETED);
    }

    @Test
    @DisplayName("분석 시작은 UPLOADED일 때 한 번만 성공하고, 처리 중이거나 끝난 업로드는 false를 돌려준다")
    void startProcessingSucceedsOnlyOnce() {
        Long uploadId = uploadService.uploadVideo(userId, storeId, video("store.mp4"), RECORDED_AT).uploadId();

        assertThat(uploadTracker.startProcessing(uploadId)).isTrue();
        assertThat(uploadTracker.startProcessing(uploadId)).isFalse();   // PROCESSING

        uploadTracker.markCompleted(uploadId);
        assertThat(uploadTracker.startProcessing(uploadId)).isFalse();   // COMPLETED
        assertThat(status(uploadId).processingStatus()).isEqualTo(ProcessingStatus.COMPLETED);
    }

    @Test
    @DisplayName("같은 업로드의 분석 시작이 동시에 요청돼도 한쪽만 성공한다")
    void concurrentStartProcessingAllowsOnlyOne() throws Exception {
        Long uploadId = uploadService.uploadVideo(userId, storeId, video("store.mp4"), RECORDED_AT).uploadId();
        int threads = 4;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(1);
        try {
            List<Future<Boolean>> results = IntStream.range(0, threads)
                    .mapToObj(i -> executor.submit(() -> {
                        ready.await();
                        return uploadTracker.startProcessing(uploadId);
                    }))
                    .toList();
            ready.countDown();

            long started = 0;
            for (Future<Boolean> result : results) {
                if (result.get(10, TimeUnit.SECONDS)) {
                    started++;
                }
            }
            assertThat(started).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("처리 시간 제한을 넘긴 PROCESSING 업로드만 FAILED로 정리한다")
    void timedOutProcessingUploadsAreMarkedFailed() {
        // 마지막 상태 변화를 1시간 전으로 돌린다 (제한 30분)
        Long staleProcessing = uploadService.uploadVideo(userId, storeId, video("a.mp4"), RECORDED_AT).uploadId();
        uploadTracker.startProcessing(staleProcessing);
        ageUpload(staleProcessing, 60);
        Long recentProcessing = uploadService.uploadVideo(userId, storeId, video("b.mp4"), RECORDED_AT).uploadId();
        uploadTracker.startProcessing(recentProcessing);

        uploadTimeoutService.markTimedOutUploadsFailed();

        UploadStatusResponse failed = status(staleProcessing);
        assertThat(failed.processingStatus()).isEqualTo(ProcessingStatus.FAILED);
        assertThat(failed.errorMessage()).isEqualTo("영상 분석 시간이 초과되었습니다. 영상을 다시 업로드해 주세요.");
        assertThat(status(recentProcessing).processingStatus()).isEqualTo(ProcessingStatus.PROCESSING);
    }

    @Test
    @DisplayName("대기 시간 제한을 넘긴 UPLOADED 업로드만 FAILED로 정리한다")
    void timedOutUploadedUploadsAreMarkedFailed() {
        // 제한 60분. 큐에서 기다리는 중일 수 있는 40분짜리는 건드리지 않는다
        Long staleUploaded = uploadService.uploadVideo(userId, storeId, video("a.mp4"), RECORDED_AT).uploadId();
        ageUpload(staleUploaded, 70);
        Long waitingUploaded = uploadService.uploadVideo(userId, storeId, video("b.mp4"), RECORDED_AT).uploadId();
        ageUpload(waitingUploaded, 40);

        uploadTimeoutService.markTimedOutUploadsFailed();

        assertThat(status(staleUploaded).processingStatus()).isEqualTo(ProcessingStatus.FAILED);
        assertThat(status(waitingUploaded).processingStatus()).isEqualTo(ProcessingStatus.UPLOADED);
    }

    private void ageUpload(Long uploadId, int minutes) {
        jdbcTemplate.update(
                "UPDATE data_uploads SET updated_at = ? WHERE id = ?",
                LocalDateTime.now().minusMinutes(minutes), uploadId);
    }

    @Test
    @DisplayName("CSV 업로드 이력은 처음부터 COMPLETED로 기록된다")
    void csvUploadIsRecordedAsCompleted() {
        Long uploadId = uploadTracker.recordCompletedCsvUpload(
                storeId, UploadType.SALES_CSV, "sales.csv", "sales/stored.csv");

        UploadStatusResponse response = status(uploadId);
        assertThat(response.uploadType()).isEqualTo(UploadType.SALES_CSV);
        assertThat(response.processingStatus()).isEqualTo(ProcessingStatus.COMPLETED);
    }

    @Test
    @DisplayName("다른 사용자의 업로드 상태는 UPLOAD_NOT_FOUND로 숨긴다")
    void uploadStatusOfOthersIsHidden() {
        Long uploadId = uploadService.uploadVideo(userId, storeId, video("store.mp4"), RECORDED_AT).uploadId();
        long otherUserId = TestIds.next();

        assertThatThrownBy(() -> uploadService.getUploadStatus(otherUserId, uploadId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.UPLOAD_NOT_FOUND);
    }

    private UploadStatusResponse status(Long uploadId) {
        return uploadService.getUploadStatus(userId, uploadId);
    }

    private static MockMultipartFile video(String filename) {
        return new MockMultipartFile("file", filename, "video/mp4", new byte[]{0, 1, 2, 3});
    }
}
