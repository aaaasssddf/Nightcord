FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2/repository \
    mvn -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
RUN groupadd --gid 10001 nightcord \
    && useradd --uid 10001 --gid nightcord --no-create-home --home-dir /app --shell /usr/sbin/nologin nightcord \
    && install -d -o nightcord -g nightcord /data
COPY --from=build /build/target/nightcord-*.jar /app/nightcord.jar

ENV SQLITE_PATH=/data/nightcord.db \
    NIGHTCORD_STORAGE_ROOT=/data/files
USER nightcord
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
    CMD curl -fsS --max-time 4 "http://127.0.0.1:${SERVER_PORT:-8080}/actuator/health" || exit 1
ENTRYPOINT ["java", "-jar", "/app/nightcord.jar"]
