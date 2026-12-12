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
     * 큐가 차면 발행한 요청 스레드가 직접 실행한다. 작업은 커밋 뒤에 제출되므로,
     * 거부하면 데이터는 저장됐는데 요청이 500으로 끝나기 때문이다.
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

    @Bean(name = "analysisExecutor")
    public Executor analysisExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("analysis-");
        executor.initialize();
        return executor;
    }
}