# syntax=docker/dockerfile:1

# ---- Build stage: Gradle wrapper로 실행 가능한 layered jar 생성 ----
FROM eclipse-temurin:17-jdk-jammy AS build
WORKDIR /workspace

# 소스 전체 복사 (build 산출물·.git·.env·업로드 파일 등은 .dockerignore로 제외)
COPY . .

# Gradle 캐시를 마운트해 재빌드를 빠르게 한다. bootJar는 테스트를 실행하지 않는다.
# plain jar를 빼고 실행 jar만 application.jar로 이름을 고정해 ENTRYPOINT가 버전에 흔들리지 않게 한다.
RUN --mount=type=cache,target=/root/.gradle \
    chmod +x gradlew && \
    ./gradlew bootJar --no-daemon && \
    cp "$(ls build/libs/*.jar | grep -v plain)" application.jar && \
    java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# ---- Runtime stage: JRE에 레이어별로 복사 ----
FROM eclipse-temurin:17-jre-jammy AS runtime
WORKDIR /app

# 코드가 LocalDateTime.now()와 cron을 JVM 기본 시간대로 계산하므로 컨테이너 기본값(UTC) 대신 서울로 맞춘다
ENV TZ=Asia/Seoul

# 비루트 사용자로 실행
RUN groupadd --system spring && useradd --system --gid spring spring

# 변경 빈도가 낮은 레이어부터 복사해 이미지 레이어 캐시 적중률을 높인다
COPY --from=build --chown=spring:spring /workspace/extracted/dependencies/ ./
COPY --from=build --chown=spring:spring /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=spring:spring /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=spring:spring /workspace/extracted/application/ ./

USER spring
EXPOSE 8080

# 설정값은 이미지에 박지 않고 런타임 env로 주입한다.
# JAVA_OPTS로 힙·GC 등을 넘길 수 있게 하고, exec로 java를 PID 1로 만들어 SIGTERM(graceful shutdown)을 받게 한다.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar application.jar"]
