# ---------------------------------------------------------------------------
# Multi-stage build for the DevFlow API.
#
# The dependency layer is cached separately from the source layer, so editing
# Java files does not re-download the world on every rebuild.
# ---------------------------------------------------------------------------

# --- Build stage -----------------------------------------------------------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

# Uses the real `mvn` from the base image rather than ./mvnw: the wrapper
# script exists to bootstrap Maven on a developer machine, which is pointless
# inside an image that already ships it.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q clean package -DskipTests

# --- Run stage -------------------------------------------------------------
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Never run the app as root.
RUN addgroup -S devflow && adduser -S devflow -G devflow

COPY --from=build /workspace/target/devflow-backend.jar app.jar
RUN chown devflow:devflow /app/app.jar
USER devflow

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseContainerSupport"
ENV SPRING_PROFILES_ACTIVE=postgres

EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=5s --start-period=40s --retries=6 \
    CMD wget -qO- http://localhost:8080/actuator/health || exit 1

# sh -c so $JAVA_OPTS expands; exec so java stays PID 1 and receives SIGTERM.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
