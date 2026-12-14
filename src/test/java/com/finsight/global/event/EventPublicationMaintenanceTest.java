package com.finsight.global.event;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.modulith.events.CompletedEventPublications;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.IncompleteEventPublications;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 이벤트 발행 기록 재처리 대상 선정과 정리 호출을 검증한다. 스프링·DB 없이 돈다.
 */
class EventPublicationMaintenanceTest {

    private static final Instant NOW = Instant.parse("2026-12-12T03:00:00Z");

    private final IncompleteEventPublications incomplete = mock(IncompleteEventPublications.class);
    private final CompletedEventPublications completed = mock(CompletedEventPublications.class);

    // 재처리: 발행 후 15분 ~ 24시간 사이, 완료 기록 보관 7일
    private final EventPublicationMaintenance maintenance = new EventPublicationMaintenance(
            incomplete, completed, Duration.ofMinutes(15), Duration.ofHours(24), Duration.ofDays(7));

    @Test
    @DisplayName("발행 후 15분이 지나고 24시간이 지나지 않은 미완료 이벤트만 재처리 대상이다")
    void resubmitTargetWindow() {
        Predicate<EventPublication> target = maintenance.resubmitTarget(NOW);

        assertThat(target.test(publishedAgo(Duration.ofMinutes(5)))).isFalse();    // 아직 처리 중일 수 있음
        assertThat(target.test(publishedAgo(Duration.ofMinutes(15)))).isTrue();    // 경계 포함
        assertThat(target.test(publishedAgo(Duration.ofHours(3)))).isTrue();
        assertThat(target.test(publishedAgo(Duration.ofHours(24)))).isTrue();      // 경계 포함
        assertThat(target.test(publishedAgo(Duration.ofHours(25)))).isFalse();     // 계속 실패하는 이벤트
    }

    @Test
    @DisplayName("주기 작업은 재처리 대상 조건으로 미완료 이벤트를 다시 제출한다")
    @SuppressWarnings("unchecked")
    void resubmitUsesTargetPredicate() {
        maintenance.resubmitIncompletePublications();

        ArgumentCaptor<Predicate<EventPublication>> captor = ArgumentCaptor.forClass(Predicate.class);
        verify(incomplete).resubmitIncompletePublications(captor.capture());
        Instant now = Instant.now();
        assertThat(captor.getValue().test(publishedAt(now.minus(Duration.ofMinutes(1))))).isFalse();
        assertThat(captor.getValue().test(publishedAt(now.minus(Duration.ofHours(1))))).isTrue();
        assertThat(captor.getValue().test(publishedAt(now.minus(Duration.ofDays(2))))).isFalse();
    }

    @Test
    @DisplayName("완료 기록 정리는 보관 기간이 지난 기록을 지운다")
    void deleteCompletedOlderThanRetention() {
        maintenance.deleteCompletedPublications();

        verify(completed).deletePublicationsOlderThan(Duration.ofDays(7));
    }

    private static EventPublication publishedAgo(Duration ago) {
        return publishedAt(NOW.minus(ago));
    }

    private static EventPublication publishedAt(Instant publishedAt) {
        EventPublication publication = mock(EventPublication.class);
        given(publication.getPublicationDate()).willReturn(publishedAt);
        return publication;
    }
}
