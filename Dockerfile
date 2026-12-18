# One Dockerfile for every service. Build a specific one with:
#   docker build --build-arg SERVICE=order-service -t routeforge/order-service .
# (docker compose does this for you.)

# ---- Stage 1: compile with the full JDK and Gradle wrapper ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
# Copy build files first so Docker can cache downloaded dependencies between builds.
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle gradle
RUN ./gradlew --version > /dev/null
COPY . .
ARG SERVICE
RUN ./gradlew ":${SERVICE}:bootJar" --no-daemon -q && cp ${SERVICE}/build/libs/${SERVICE}-*.jar /app.jar

# ---- Stage 2: small runtime image with only the JRE and the jar ----
# Ubuntu-based (glibc). Alpine (musl) would break OR-Tools' native library.
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 1001 app
USER app
COPY --from=build /app.jar /app.jar
# Container-aware heap sizing: use up to 75% of the container's memory limit.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app.jar"]
