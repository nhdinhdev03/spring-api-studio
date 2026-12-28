# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml .
COPY spring-api-studio-autoconfigure ./spring-api-studio-autoconfigure
COPY spring-api-studio-starter ./spring-api-studio-starter
COPY spring-api-studio-demo ./spring-api-studio-demo
RUN mvn -B -DskipTests package

FROM eclipse-temurin:17-jre-jammy
WORKDIR /app
COPY --from=build /workspace/spring-api-studio-demo/target/spring-api-studio-demo-*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
