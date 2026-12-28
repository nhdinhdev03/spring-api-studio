# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml .
COPY spring-api-studio-autoconfigure/pom.xml spring-api-studio-autoconfigure/
COPY spring-api-studio-starter/pom.xml spring-api-studio-starter/
COPY spring-api-studio-test/pom.xml spring-api-studio-test/
COPY spring-api-studio-demo/pom.xml spring-api-studio-demo/
# Populate /root/.m2 in the build-stage layer so BuildKit GHA cache persists it (final runtime image only copies extracted/).
RUN mvn -B -ntp dependency:go-offline -DskipTests

COPY spring-api-studio-autoconfigure/src spring-api-studio-autoconfigure/src
COPY spring-api-studio-starter/src spring-api-studio-starter/src
COPY spring-api-studio-test/src spring-api-studio-test/src
COPY spring-api-studio-demo/src spring-api-studio-demo/src

ARG SKIP_TESTS=false
RUN mvn -B -ntp clean package -DskipTests=${SKIP_TESTS}
RUN set -eux; \
    JAR="$(find spring-api-studio-demo/target -maxdepth 1 -type f -name 'spring-api-studio-demo-*.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar' ! -name '*.original')"; \
    test "$(echo "${JAR}" | wc -l)" -eq 1; \
    java -Djarmode=tools -jar "${JAR}" extract --layers --launcher --destination extracted

FROM eclipse-temurin:21-jre-noble
RUN set -eux; \
    if ! command -v curl >/dev/null 2>&1; then \
        apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*; \
    fi; \
    groupadd --system --gid 10001 studio; \
    useradd --system --uid 10001 --gid 10001 --home-dir /app --shell /usr/sbin/nologin studio
WORKDIR /app

COPY --from=build --chown=10001:10001 /workspace/extracted/dependencies/ ./
COPY --from=build --chown=10001:10001 /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=10001:10001 /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=10001:10001 /workspace/extracted/application/ ./

USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
    CMD curl -fsS http://localhost:8080/api-studio/internal/info || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:InitialRAMPercentage=25.0", "-XX:+ExitOnOutOfMemoryError", "org.springframework.boot.loader.launch.JarLauncher"]
