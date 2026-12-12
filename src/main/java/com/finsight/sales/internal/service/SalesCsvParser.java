package com.finsight.sales.internal.service;

import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.opencsv.CSVReader;
import com.opencsv.exceptions.CsvValidationException;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 매출 CSV 파서. 헤더로 두 형식을 구분한다.
 *
 * <ul>
 *     <li>일자별: {@code date,salesAmount,transactionCount}</li>
 *     <li>시간대별: {@code date,hour,salesAmount,transactionCount} (hour는 0~23)</li>
 * </ul>
 */
@Component
public class SalesCsvParser {

    private static final int MAX_HOUR = 23;

    // 파싱 결과 한 줄 (정상 행). 일자별 형식이면 hour는 null
    public record SalesRow(
            LocalDate date,
            Integer hour,
            long salesAmount,
            int transactionCount
    ) {}

    // 파싱 전체 결과: 정상 행들 + 스킵된(오류) 행 수 + 시간대별 형식 여부
    public record ParseResult(
            List<SalesRow> rows,
            int skippedRows,
            boolean hourly
    ) {}

    public ParseResult parse(MultipartFile file) {
        List<SalesRow> rows = new ArrayList<>();
        int skipped = 0;
        boolean hourly;

        try (CSVReader reader = new CSVReader(
                new BufferedReader(new InputStreamReader(
                        file.getInputStream(), StandardCharsets.UTF_8)))) {

            String[] header = reader.readNext();
            if (header == null) {
                throw new BusinessException(ErrorCode.EMPTY_FILE);
            }
            // 헤더 검증: date,salesAmount,transactionCount 또는 date,hour,salesAmount,transactionCount
            hourly = isHourlyHeader(header);

            String[] line;
            while ((line = reader.readNext()) != null) {
                // 빈 줄 skip
                if (line.length == 0
                        || (line.length == 1 && line[0].isBlank())) {
                    continue;
                }
                try {
                    rows.add(hourly ? toHourlyRow(line) : toDailyRow(line));
                } catch (Exception e) {
                    // 행 하나가 깨져도 전체 실패시키지 않고 스킵 카운트만 증가
                    skipped++;
                }
            }

        } catch (IOException | CsvValidationException e) {
            throw new BusinessException(ErrorCode.CSV_PARSE_ERROR);
        }

        if (rows.isEmpty()) {
            // 정상 행이 하나도 없으면 잘못된 파일로 간주
            throw new BusinessException(ErrorCode.CSV_NO_VALID_ROWS);
        }

        return new ParseResult(rows, skipped, hourly);
    }

    // 헤더가 시간대별 형식이면 true, 일자별 형식이면 false. 둘 다 아니면 CSV_INVALID_HEADER
    private boolean isHourlyHeader(String[] header) {
        if (matches(header, "date", "salesAmount", "transactionCount")) {
            return false;
        }
        if (matches(header, "date", "hour", "salesAmount", "transactionCount")) {
            return true;
        }
        throw new BusinessException(ErrorCode.CSV_INVALID_HEADER);
    }

    private boolean matches(String[] header, String... expected) {
        if (header.length < expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if (!header[i].trim().equalsIgnoreCase(expected[i])) {
                return false;
            }
        }
        return true;
    }

    private SalesRow toDailyRow(String[] line) {
        LocalDate date = LocalDate.parse(line[0].trim());  // yyyy-MM-dd
        long salesAmount = Long.parseLong(line[1].trim());
        int transactionCount = Integer.parseInt(line[2].trim());

        validateAmounts(salesAmount, transactionCount);
        return new SalesRow(date, null, salesAmount, transactionCount);
    }

    private SalesRow toHourlyRow(String[] line) {
        LocalDate date = LocalDate.parse(line[0].trim());  // yyyy-MM-dd
        int hour = Integer.parseInt(line[1].trim());
        long salesAmount = Long.parseLong(line[2].trim());
        int transactionCount = Integer.parseInt(line[3].trim());

        if (hour < 0 || hour > MAX_HOUR) {
            throw new IllegalArgumentException("시간대 범위 밖");
        }
        validateAmounts(salesAmount, transactionCount);
        return new SalesRow(date, hour, salesAmount, transactionCount);
    }

    private void validateAmounts(long salesAmount, int transactionCount) {
        if (salesAmount < 0 || transactionCount < 0) {
            throw new IllegalArgumentException("음수 값");
        }
    }
}