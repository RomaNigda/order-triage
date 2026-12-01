# syntax=docker/dockerfile:1
FROM eclipse-temurin:25-jdk-noble AS build
WORKDIR /workspace
COPY .mvn/ .mvn/
COPY pom.xml mvnw ./
COPY order-mcp-server/pom.xml order-mcp-server/
COPY triage-api/pom.xml triage-api/
COPY order-mcp-server/src/ order-mcp-server/src/
COPY triage-api/src/ triage-api/src/
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -DskipTests package

FROM eclipse-temurin:25-jre-noble AS runtime
WORKDIR /app
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM runtime AS order-mcp-server
COPY --from=build /workspace/order-mcp-server/target/*.jar /app/app.jar

FROM runtime AS triage-api
COPY --from=build /workspace/triage-api/target/*.jar /app/app.jar
