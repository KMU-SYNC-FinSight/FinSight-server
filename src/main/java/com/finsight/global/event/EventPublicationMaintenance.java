package com.finsight.global.event;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.modulith.events.CompletedEventPublications;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/**
 * 모듈 간 이벤트 발행 기록(EVENT_PUBLICATION)의 재처리와 정리를 맡는다.
 *
 * <ul>
 *     <li>재처리: 리스너가 실패해 미완료로 남은 이벤트를 주기적으로 다시 처리한다.
 *     발행 후 {@code older-than}이 지난 것만 대상으로 한다. 아직 처리 중일 수 있는 이벤트(영상 분석은 최대 10분)를 건드리지 않기 위해서다.
 *     발행 후 {@code within}이 지난 것은 계속 실패하는 이벤트로 보고 자동 재처리에서 뺀다 (테이블에 남으므로 직접 확인한다).</li>
 *     <li>정리: 완료된 기록은 {@code completed-retention}이 지나면 지운다.</li>
 * </ul>
 *
 * <p>리스너는 재처리돼도 결과가 같아야 한다 (점수 재계산은 멱등, 영상 분석은 UPLOADED일 때만 시작).
 * 재시작 시 일괄 재발행({@code spring.modulith.events.republish-outstanding-events-on-restart})은 쓰지 않는다.
 * 기한이 지난 실패 이벤트까지 재시작마다 다시 돌기 때문이다. 재시작 뒤에도 이 주기 작업이 같은 기준으로 처리한다.
 */
@Slf4j
@Component
public class EventPublicationMaintenance {

    private final IncompleteEventPublications incompleteEventPublications;
    private final CompletedEventPublications completedEventPublications;
    private final Duration resubmitOlderThan;
    private final Duration resubmitWithin;
    private final Duration completedRetention;

    public EventPublicationMaintenance(
            IncompleteEventPublications incompleteEventPublications,
            CompletedEventPublications completedEventPublications,
            @Value("${event-publication.resubmit.older-than}") Duration resubmitOlderThan,
            @Value("${event-publication.resubmit.within}") Duration resubmitWithin,
            @Value("${event-publication.completed-retention}") Duration completedRetention
    ) {
        this.incompleteEventPublications = incompleteEventPublications;
        this.completedEventPublications = completedEventPublications;
        this.resubmitOlderThan = resubmitOlderThan;
        this.resubmitWithin = resubmitWithin;
        this.completedRetention = completedRetention;
    }

    @Scheduled(
            initialDelayString = "${event-publication.resubmit.interval}",
            fixedDelayString = "${event-publication.resubmit.interval}"
    )
    public void resubmitIncompletePublications() {
        AtomicInteger count = new AtomicInteger();
        Predicate<EventPublication> target = resubmitTarget(Instant.now());

        incompleteEventPublications.resubmitIncompletePublications(publication -> {
            boolean matched = target.test(publication);
            if (matched) {
                count.incrementAndGet();
            }
            return matched;
        });

        if (count.get() > 0) {
            log.info("미완료 이벤트 재처리: count={}", count.get());
        }
    }

    @Scheduled(cron = "${event-publication.cleanup-cron}", zone = "Asia/Seoul")
    public void deleteCompletedPublications() {
        completedEventPublications.deletePublicationsOlderThan(completedRetention);
        log.info("완료된 이벤트 발행 기록 정리: olderThan={}", completedRetention);
    }

    /**
     * 재처리 대상: 발행 시각이 [now - within, now - olderThan] 사이인 미완료 이벤트.
     */
    Predicate<EventPublication> resubmitTarget(Instant now) {
        Instant newest = now.minus(resubmitOlderThan);
        Instant oldest = now.minus(resubmitWithin);
        return publication -> {
            Instant publishedAt = publication.getPublicationDate();
            return !publishedAt.isAfter(newest) && !publishedAt.isBefore(oldest);
        };
    }
}
