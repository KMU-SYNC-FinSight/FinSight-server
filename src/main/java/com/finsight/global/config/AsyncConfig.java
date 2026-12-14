package com.finsight.global.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class AsyncConfig {

    /**
     * 이름을 지정하지 않은 @Async의 기본 실행기.
     * 모듈 간 이벤트 리스너(@ApplicationModuleListener, 예: 운영 점수 재계산)가 여기서 돈다.
     * 영상 분석(analysisExecutor)과 분리해, 오래 걸리는 분석이 다른 이벤트 처리를 막지 않게 한다.
     * 큐가 차면 발행한 요청 스레드가 직접 실행한다. 작업은 커밋 뒤(afterCompletion)에 제출되므로,
     * 거부하면 예외가 로그로만 남고 작업이 사라지기 때문이다. 요청은 성공으로 응답한다.
     */
    @Bean(name = "taskExecutor")
    public Executor taskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setThreadNamePrefix("event-");
        executor.initialize();
        return executor;
    }

    /**
     * 영상 분석 전용 실행기. 한 건이 스레드를 최대 10분 붙잡는다.
     * ThreadPoolExecutor는 큐가 다 차야 core를 넘어 스레드를 늘린다. 업로드 동시성 제한(PendingVideoLimiter)
     * 때문에 큐가 찰 일이 없으므로, core를 max와 같게 둬야 4개가 모두 돈다.
     */
    @Bean(name = "analysisExecutor")
    public Executor analysisExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("analysis-");
        executor.initialize();
        return executor;
    }
}