package com.finsight.sales;

import com.finsight.TestIds;
import com.finsight.TestcontainersConfiguration;
import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.finsight.global.ratelimit.UploadRateLimiter;
import com.finsight.global.storage.FileStorage;
import com.finsight.sales.internal.dto.SalesUploadResponse;
import com.finsight.sales.internal.service.SalesService;
import com.finsight.store.StoreQuery;
import com.finsight.store.StoreSummary;
import com.finsight.upload.UploadTracker;
import com.finsight.upload.UploadType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.AssertablePublishedEvents;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * sales 모듈 통합 테스트. 의존 모듈(store, upload)과 파일 저장소는 mock으로 둔다.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SalesModuleIntegrationTests {

    @Autowired
    SalesService salesService;

    @Autowired
    SalesMetricQuery salesMetricQuery;

    @MockitoBean
    StoreQuery storeQuery;

    @MockitoBean
    UploadTracker uploadTracker;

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
        given(fileStorage.store(any(), eq("sales"))).willReturn("sales/stored.csv");
        given(uploadTracker.recordCompletedCsvUpload(eq(storeId), eq(UploadType.SALES_CSV), anyString(), anyString()))
                .willReturn(TestIds.next());
    }

    @Test
    @DisplayName("CSV를 올리면 일자별 매출을 저장하고 커밋 후 처리를 위해 SalesDataChangedEvent를 발행한다")
    void uploadStoresDailySalesAndPublishesEvent(AssertablePublishedEvents events) {
        SalesUploadResponse response = salesService.uploadSalesCsv(userId, storeId, csv("""
                date,salesAmount,transactionCount
                2026-11-01,300000,30
                2026-11-02,320000,32
                """));

        assertThat(response.insertedRows()).isEqualTo(2);
        assertThat(response.updatedRows()).isZero();
        assertThat(salesMetricQuery.findAllByStoreId(storeId)).containsExactly(
                new DailySales(LocalDate.of(2026, 11, 1), 300_000, 30),
                new DailySales(LocalDate.of(2026, 11, 2), 320_000, 32)
        );
        assertThat(events)
                .contains(SalesDataChangedEvent.class)
                .matching(SalesDataChangedEvent::storeId, storeId);
        verify(uploadTracker).recordCompletedCsvUpload(storeId, UploadType.SALES_CSV, "sales.csv", "sales/stored.csv");
    }

    @Test
    @DisplayName("같은 날짜를 다시 올리면 최신 값으로 덮어쓴다")
    void reuploadOverwritesSameDate() {
        salesService.uploadSalesCsv(userId, storeId, csv("""
                date,salesAmount,transactionCount
                2026-11-01,300000,30
                """));

        SalesUploadResponse response = salesService.uploadSalesCsv(userId, storeId, csv("""
                date,salesAmount,transactionCount
                2026-11-01,350000,35
                2026-11-02,320000,32
                """));

        assertThat(response.insertedRows()).isEqualTo(1);
        assertThat(response.updatedRows()).isEqualTo(1);
        assertThat(salesMetricQuery.findAllByStoreId(storeId)).containsExactly(
                new DailySales(LocalDate.of(2026, 11, 1), 350_000, 35),
                new DailySales(LocalDate.of(2026, 11, 2), 320_000, 32)
        );
    }

    @Test
    @DisplayName("형식이 틀린 행은 건너뛰고 건수만 센다")
    void invalidRowsAreSkipped() {
        SalesUploadResponse response = salesService.uploadSalesCsv(userId, storeId, csv("""
                date,salesAmount,transactionCount
                2026-11-01,300000,30
                2026-13-40,100,1
                2026-11-02,-5,1
                """));

        assertThat(response.totalRows()).isEqualTo(3);
        assertThat(response.insertedRows()).isEqualTo(1);
        assertThat(response.skippedRows()).isEqualTo(2);
    }

    @Test
    @DisplayName("헤더가 틀리면 저장·이벤트 발행 없이 CSV_INVALID_HEADER를 던진다")
    void invalidHeaderRejectsWithoutSideEffects(AssertablePublishedEvents events) {
        assertThatThrownBy(() -> salesService.uploadSalesCsv(userId, storeId, csv("""
                day,amount,count
                2026-11-01,300000,30
                """)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.CSV_INVALID_HEADER);

        assertThat(salesMetricQuery.findAllByStoreId(storeId)).isEmpty();
        assertThat(events.ofType(SalesDataChangedEvent.class)
                .matching(SalesDataChangedEvent::storeId, storeId)).isEmpty();
        verify(fileStorage, never()).store(any(), anyString());
    }

    @Test
    @DisplayName("CSV가 아닌 파일은 UNSUPPORTED_FILE_TYPE을 던진다")
    void nonCsvFileIsRejected() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "sales.xlsx", "application/octet-stream", new byte[]{1, 2, 3});

        assertThatThrownBy(() -> salesService.uploadSalesCsv(userId, storeId, file))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);
    }

    @Test
    @DisplayName("시간대별 CSV를 올리면 시간대별로 저장하고 일자별 매출은 그 날짜 시간대 합계가 된다")
    void hourlyUploadStoresHoursAndDailyTotals() {
        SalesUploadResponse response = salesService.uploadSalesCsv(userId, storeId, csv("""
                date,hour,salesAmount,transactionCount
                2026-11-01,11,50000,5
                2026-11-01,12,120000,10
                2026-11-02,12,80000,7
                2026-11-02,24,1000,1
                """));

        assertThat(response.insertedRows()).isEqualTo(3);
        assertThat(response.skippedRows()).isEqualTo(1);   // hour 24는 범위 밖
        assertThat(salesMetricQuery.findHourlyByStoreId(storeId, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2)))
                .containsExactly(
                        new HourlySales(LocalDate.of(2026, 11, 1), 11, 50_000, 5),
                        new HourlySales(LocalDate.of(2026, 11, 1), 12, 120_000, 10),
                        new HourlySales(LocalDate.of(2026, 11, 2), 12, 80_000, 7)
                );
        assertThat(salesMetricQuery.findAllByStoreId(storeId)).containsExactly(
                new DailySales(LocalDate.of(2026, 11, 1), 170_000, 15),
                new DailySales(LocalDate.of(2026, 11, 2), 80_000, 7)
        );
        assertThat(salesMetricQuery.findLatestHourlyDate(storeId)).hasValue(LocalDate.of(2026, 11, 2));
    }

    @Test
    @DisplayName("일부 시간대만 다시 올리면 그 시간대만 덮어쓰고 일자별 합계를 다시 맞춘다")
    void partialHourlyReuploadRecomputesDailyTotal() {
        salesService.uploadSalesCsv(userId, storeId, csv("""
                date,hour,salesAmount,transactionCount
                2026-11-01,11,50000,5
                2026-11-01,12,120000,10
                """));

        SalesUploadResponse response = salesService.uploadSalesCsv(userId, storeId, csv("""
                date,hour,salesAmount,transactionCount
                2026-11-01,12,100000,9
                2026-11-01,13,30000,3
                """));

        assertThat(response.insertedRows()).isEqualTo(1);
        assertThat(response.updatedRows()).isEqualTo(1);
        assertThat(salesMetricQuery.findAllByStoreId(storeId))
                .containsExactly(new DailySales(LocalDate.of(2026, 11, 1), 180_000, 17));
    }

    @Test
    @DisplayName("시간대별로 올린 날짜를 일자별 CSV로 덮어쓰면 그 날짜의 시간대 내역을 지운다")
    void dailyUploadRemovesHourlyRowsOfSameDate() {
        salesService.uploadSalesCsv(userId, storeId, csv("""
                date,hour,salesAmount,transactionCount
                2026-11-01,12,120000,10
                2026-11-02,12,80000,7
                """));

        salesService.uploadSalesCsv(userId, storeId, csv("""
                date,salesAmount,transactionCount
                2026-11-01,300000,30
                """));

        assertThat(salesMetricQuery.findHourlyByStoreId(storeId, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2)))
                .containsExactly(new HourlySales(LocalDate.of(2026, 11, 2), 12, 80_000, 7));
        assertThat(salesMetricQuery.findAllByStoreId(storeId)).containsExactly(
                new DailySales(LocalDate.of(2026, 11, 1), 300_000, 30),
                new DailySales(LocalDate.of(2026, 11, 2), 80_000, 7)
        );
    }

    private static MockMultipartFile csv(String content) {
        return new MockMultipartFile("file", "sales.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8));
    }
}
