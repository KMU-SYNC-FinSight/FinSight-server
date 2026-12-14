package com.finsight.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 주기 작업(@Scheduled)을 켠다.
 *
 * <p>지금 주기 작업은 이벤트 발행 기록 정리({@code EventPublicationMaintenance})와
 * 처리 시간이 초과된 업로드 정리뿐이다. 서버가 한 대라는 전제로, 여러 인스턴스 사이 중복 실행은 막지 않는다.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
