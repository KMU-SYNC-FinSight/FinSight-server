package com.finsight.global.ratelimit;

import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 업로드 API(영상·매출 CSV)의 사용자별 처리율 제한. 사용자마다 토큰 버킷 하나를 두 API가 함께 쓴다.
 *
 * <p>용량만큼은 한 번에 몰아 올릴 수 있고(여러 날짜 CSV 등), 그 뒤로는 분당 충전 속도만큼만 허용한다.
 * 버킷은 서버 메모리에 있다. 서버를 여러 대로 늘리면 버킷 상태를 Redis 등으로 옮겨야 한다.
 */
@Component
public class UploadRateLimiter {

    // 이 시간 동안 요청이 없으면 버킷을 버린다. 그때쯤이면 버킷이 이미 가득 차 있으므로 새로 만들어도 같다
    private static final Duration IDLE_BUCKET_EXPIRY = Duration.ofMinutes(10);
    private static final Duration REFILL_PERIOD = Duration.ofMinutes(1);

    private final Cache<Long, Bucket> buckets;
    private final long capacity;
    private final long refillPerMinute;

    public UploadRateLimiter(
            @Value("${file.upload.rate-limit.capacity}") long capacity,
            @Value("${file.upload.rate-limit.refill-per-minute}") long refillPerMinute
    ) {
        this.capacity = capacity;
        this.refillPerMinute = refillPerMinute;
        this.buckets = Caffeine.newBuilder()
                .expireAfterAccess(IDLE_BUCKET_EXPIRY)
                .build();
    }

    /**
     * 사용자의 버킷에서 토큰 하나를 쓴다. 남은 토큰이 없으면 TOO_MANY_UPLOAD_REQUESTS를 던진다.
     */
    public void consume(Long userId) {
        Bucket bucket = buckets.get(userId, key -> newBucket());
        if (!bucket.tryConsume(1)) {
            throw new BusinessException(ErrorCode.TOO_MANY_UPLOAD_REQUESTS);
        }
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.builder()
                        .capacity(capacity)
                        .refillGreedy(refillPerMinute, REFILL_PERIOD)
                        .build())
                .build();
    }
}
