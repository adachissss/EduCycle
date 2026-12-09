# 多阶段构建：Gradle 构建 → JRE 21 精简镜像，非 root 运行
FROM gradle:9.3.1-jdk21 AS build
WORKDIR /src
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle
COPY --chown=gradle:gradle gradlew ./
RUN ./gradlew --no-daemon dependencies --configuration runtimeClasspath
COPY src ./src
RUN ./gradlew --no-daemon bootJar

FROM eclipse-temurin:21-jre
RUN useradd -r -u 10001 educycle \
    && mkdir -p /data/educycle/files \
    && chown -R educycle:educycle /data
USER educycle
WORKDIR /app
ENV EDUCYCLE_FILE_DIR=/data/educycle/files
COPY --from=build --chown=educycle:educycle /src/build/libs/*.jar app.jar
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
    CMD bash -c "exec 3<>/dev/tcp/127.0.0.1/8080 && echo -e 'GET /actuator/health HTTP/1.1\\r\\nHost: localhost\\r\\nConnection: close\\r\\n\\r\\n' >&3 && grep -q '\\"UP\\"' <&3" || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
