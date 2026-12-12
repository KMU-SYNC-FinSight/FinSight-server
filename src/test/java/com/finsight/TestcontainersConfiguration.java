package com.finsight;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 통합 테스트용 PostgreSQL 컨테이너. 배포 DB(Supabase)와 같은 PostgreSQL 17을 쓴다.
 *
 * <p>{@code @ServiceConnection}이 컨테이너 접속 정보로 datasource를 덮어쓴다.
 * 모듈 테스트마다 스프링 컨텍스트가 따로 뜨므로, 컨테이너는 static 하나를 모든 컨텍스트가 같이 쓴다.
 * 컨텍스트가 닫혀도 멈추지 않게 destroyMethod를 비워 두고, 정리는 JVM 종료 시 Testcontainers(Ryuk)가 한다.
 *
 * <p>테스트끼리 DB를 공유하므로, 각 테스트는 겹치지 않는 매장 ID를 써서 서로의 데이터를 건드리지 않는다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:17"));

    @Bean(destroyMethod = "")
    @ServiceConnection
    PostgreSQLContainer<?> postgresContainer() {
        return POSTGRES;
    }
}
