# syntax=docker/dockerfile:1

# ---- Build: compile the application with the Maven wrapper ----
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw
# Dependencies are cached in a build cache mount, so only source changes trigger a recompile.
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q dependency:go-offline
COPY src src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -DskipTests package \
    && cp target/minivercel-backend-*.jar /app.jar

# ---- Run: JRE only, non-root user ----
FROM eclipse-temurin:21-jre-alpine
# The worker drives builds through the docker CLI (talking to the mounted Docker socket).
RUN apk add --no-cache docker-cli \
    && addgroup -S -g 10001 app && adduser -S -u 10001 -G app app \
    && mkdir -p /data/artifacts && chown -R app:app /data
USER app
WORKDIR /app
COPY --from=build /app.jar app.jar
ENV STORAGE_ROOT=/data/artifacts
EXPOSE 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
