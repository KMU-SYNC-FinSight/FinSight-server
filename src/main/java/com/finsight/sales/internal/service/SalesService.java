package com.finsight.sales.internal.service;

import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.finsight.global.ratelimit.UploadRateLimiter;
import com.finsight.global.storage.FileStorage;
import com.finsight.sales.SalesDataChangedEvent;
import com.finsight.sales.internal.domain.SalesHourlyMetric;
import com.finsight.sales.internal.domain.SalesMetric;
import com.finsight.sales.internal.dto.SalesUploadResponse;
import com.finsight.sales.internal.repository.SalesHourlyMetricRepository;
import com.finsight.sales.internal.repository.SalesMetricRepository;
import com.finsight.sales.internal.service.SalesCsvParser.ParseResult;
import com.finsight.sales.internal.service.SalesCsvParser.SalesRow;
import com.finsight.store.StoreQuery;
import com.finsight.store.StoreSummary;
import com.finsight.upload.UploadTracker;
import com.finsight.upload.UploadType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

@Service
@RequiredArgsConstructor
public class SalesService {

    private final StoreQuery storeQuery;
    private final UploadTracker uploadTracker;
    private final SalesMetricRepository salesMetricRepository;
    private final SalesHourlyMetricRepository salesHourlyMetricRepository;
    private final SalesCsvParser salesCsvParser;
    private final FileStorage fileStorage;
    private final ApplicationEventPublisher eventPublisher;
    private final UploadRateLimiter uploadRateLimiter;

    @Transactional
    public SalesUploadResponse uploadSalesCsv(
            Long userId,
            Long storeId,
            MultipartFile file
    ) {
        // 사용자별 업로드 처리율 제한 (영상 업로드와 버킷 공유)
        uploadRateLimiter.consume(userId);

        // 1. 매장 소유권 확인
        StoreSummary store = storeQuery.getOwnedStore(userId, storeId);

        // 2. 파일 기본 검증 (확장자)
        validateCsvFile(file);

        // 3. 파싱 (헤더/행 검증 포함)
        ParseResult parseResult = salesCsvParser.parse(file);

        // 4. 원본 저장 + 업로드 이력 (COMPLETED)
        String storedPath = fileStorage.store(file, "sales");
        Long uploadId = uploadTracker.recordCompletedCsvUpload(
                store.storeId(),
                UploadType.SALES_CSV,
                file.getOriginalFilename(),
                storedPath
        );

        // 5. 행별 upsert (덮어쓰기)
        UpsertCount count = parseResult.hourly()
                ? upsertHourlyRows(store.storeId(), uploadId, parseResult.rows())
                : upsertDailyRows(store.storeId(), uploadId, parseResult.rows());

        // 6. 커밋 후 score 모듈이 운영 점수를 다시 계산한다
        eventPublisher.publishEvent(new SalesDataChangedEvent(store.storeId()));

        return new SalesUploadResponse(
                uploadId,
                parseResult.rows().size() + parseResult.skippedRows(),
                count.inserted(),
                count.updated(),
                parseResult.skippedRows()
        );
    }

    // 일자별 CSV: 날짜별로 덮어쓰고, 그 날짜의 시간대 내역은 지운다 (최신 업로드가 기준)
    private UpsertCount upsertDailyRows(Long storeId, Long uploadId, List<SalesRow> rows) {
        int inserted = 0;
        int updated = 0;
        for (SalesRow row : rows) {
            if (upsertDaily(storeId, uploadId, row.date(), row.salesAmount(), row.transactionCount())) {
                inserted++;
            } else {
                updated++;
            }
            salesHourlyMetricRepository.deleteByStoreIdAndMetricDate(storeId, row.date());
        }
        return new UpsertCount(inserted, updated);
    }

    // 시간대별 CSV: 날짜·시간대별로 덮어쓰고, 바뀐 날짜의 일자별 매출을 그 날짜 시간대 합계로 다시 맞춘다
    private UpsertCount upsertHourlyRows(Long storeId, Long uploadId, List<SalesRow> rows) {
        int inserted = 0;
        int updated = 0;
        Set<LocalDate> changedDates = new TreeSet<>();
        for (SalesRow row : rows) {
            Optional<SalesHourlyMetric> existing =
                    salesHourlyMetricRepository.findByStoreIdAndMetricDateAndMetricHour(
                            storeId, row.date(), row.hour());
            if (existing.isPresent()) {
                existing.get().update(uploadId, row.salesAmount(), row.transactionCount());
                updated++;
            } else {
                salesHourlyMetricRepository.save(SalesHourlyMetric.create(
                        storeId, uploadId, row.date(), row.hour(),
                        row.salesAmount(), row.transactionCount()));
                inserted++;
            }
            changedDates.add(row.date());
        }

        for (LocalDate date : changedDates) {
            List<SalesHourlyMetric> hours =
                    salesHourlyMetricRepository.findByStoreIdAndMetricDate(storeId, date);
            long salesAmount = hours.stream().mapToLong(SalesHourlyMetric::getSalesAmount).sum();
            int transactionCount = hours.stream().mapToInt(SalesHourlyMetric::getTransactionCount).sum();
            upsertDaily(storeId, uploadId, date, salesAmount, transactionCount);
        }
        return new UpsertCount(inserted, updated);
    }

    // 일자별 매출 덮어쓰기. 새로 만들었으면 true
    private boolean upsertDaily(
            Long storeId,
            Long uploadId,
            LocalDate date,
            long salesAmount,
            int transactionCount
    ) {
        Optional<SalesMetric> existing =
                salesMetricRepository.findByStoreIdAndMetricDate(storeId, date);
        if (existing.isPresent()) {
            existing.get().update(uploadId, salesAmount, transactionCount);
            return false;
        }
        salesMetricRepository.save(SalesMetric.create(
                storeId, uploadId, date, salesAmount, transactionCount));
        return true;
    }

    private record UpsertCount(int inserted, int updated) {}

    private void validateCsvFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.EMPTY_FILE);
        }
        String name = file.getOriginalFilename();
        if (name == null
                || !name.toLowerCase(Locale.ROOT).endsWith(".csv")) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE);
        }
    }
}