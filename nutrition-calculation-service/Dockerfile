# =============================================================================
# Nutrition Calculation Service — Dockerfile
# =============================================================================
# Multi-stage build:
#   Stage 1 (builder) — Maven compiles and packages the Spring Boot fat JAR
#   Stage 2 (runtime) — Lightweight JRE image runs the JAR
#
# This keeps the final image small (~300 MB) by excluding Maven, source
# code, and the full JDK from the runtime layer.
# =============================================================================

# ---------------------------------------------------------------------------
# Stage 1: Build
# ---------------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-17 AS builder

WORKDIR /build

# Copy POM first for dependency layer caching
COPY pom.xml .
RUN mvn dependency:go-offline -B

# Copy source and build the fat JAR
COPY src ./src
RUN mvn package -DskipTests -B

# ---------------------------------------------------------------------------
# Stage 2: Runtime
# ---------------------------------------------------------------------------
FROM eclipse-temurin:17-jre-jammy

WORKDIR /app

# Copy the fat JAR from the builder stage
COPY --from=builder /build/target/*.jar app.jar

# Expose the application port
EXPOSE 8082

# JVM tuning for containerised workloads:
#   -XX:+UseContainerSupport   → respect cgroup memory/CPU limits
#   -XX:MaxRAMPercentage=75.0  → use at most 75% of the container's RAM
ENTRYPOINT ["java", \
            "-XX:+UseContainerSupport", \
            "-XX:MaxRAMPercentage=75.0", \
            "-jar", "app.jar"]
