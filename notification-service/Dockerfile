# syntax=docker/dockerfile:1.7
# ^ Tells Docker to use the newer BuildKit Dockerfile syntax (needed for the "--mount=type=cache" lines below).
#   This line MUST stay the very first line of the file.
#
# =====================================================================================================
# notification-service  -  container image
# Notification service: sends each guest's confirmation email exactly once.
#
# HOW TO BUILD (run from the REPOSITORY ROOT, the folder that contains platform-common/ and notification-service/):
#     docker build -f notification-service/Dockerfile -t hotel-platform/notification-service:1.0.0 .
# The trailing "." is the build context = the repository root. It must be the root (not the service
# folder) because this build also needs the shared library in platform-common/.
# Normally you do not run this by hand: "docker compose up --build" does it for you.
# =====================================================================================================

# ---------- STAGE 1 of 2: BUILD the jar (this stage is thrown away afterwards) ----------

# Start from an image that already has Maven 3.9 and a full JDK 17. The JDK is only needed to compile;
# it will NOT be part of the final image, which keeps the final image small.
FROM maven:3.9-eclipse-temurin-17 AS build

# Create the folder /build inside the image and make it the current folder for all instructions below.
WORKDIR /build

# Copy the shared library project (its pom.xml and src/) into the image.
# (.dockerignore already excludes target/ and node_modules/, so only real source files are copied.)
COPY platform-common/ platform-common/

# Copy this service's project (its pom.xml and src/) into the image.
COPY notification-service/ notification-service/

# Build everything in ONE command (one RUN = one cached layer):
#   --mount=type=cache,target=/root/.m2   keep the Maven download folder between builds, so libraries are
#                                         not downloaded again every time (faster builds; not stored in the image).
#   mvn -B                                 "batch mode": no coloured/interactive output, clean logs.
#   -f platform-common/pom.xml install     compile the shared library and install it into the local Maven repository,
#                                         so the next command can find com.hotel.common:platform-common:1.0.0.
#   -DskipTests                            do not run unit tests inside the image build (run them in your CI instead).
#   &&                                     only continue if the previous command succeeded.
#   -f notification-service/pom.xml package            compile this service and package it as one runnable "fat" jar.
# NOTE: if this service's pom.xml does not use platform-common, the first mvn command is harmless but unnecessary.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -f platform-common/pom.xml install -DskipTests && \
    mvn -B -f notification-service/pom.xml package -DskipTests

# ---------- STAGE 2 of 2: RUNTIME image (this is what you actually ship) ----------

# Start again from a small image with only a Java 17 RUNTIME (JRE, no compiler, no Maven).
# "jammy" = Ubuntu 22.04; this tag also exists for ARM (Apple Silicon Macs), unlike some "alpine" tags.
FROM eclipse-temurin:17-jre-jammy

# Add a few descriptive labels (visible with "docker inspect"); they do not change behaviour.
LABEL org.opencontainers.image.title="notification-service" \
      org.opencontainers.image.description="Notification service: sends each guest's confirmation email exactly once."

# Install curl, which the HEALTHCHECK below uses, then delete the package lists to keep the image small.
#   --no-install-recommends   install only what is strictly required.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# Create a normal (non-root) user and group called "app", with the fixed numeric id 1000.
# Running as root inside a container is a security risk: if the app were ever hacked, the attacker would not get root.
# A NUMERIC id matters: Kubernetes "runAsNonRoot" can only verify a numeric user (a name like "app" cannot be checked).
RUN groupadd --system --gid 1000 app && useradd --system --uid 1000 --gid app --no-create-home --shell /usr/sbin/nologin app

# Use /app as the working folder for the running service.
WORKDIR /app

# Copy ONLY the finished jar out of the build stage (nothing else from stage 1 comes along).
#   target/*.jar              matches the single runnable jar (Spring Boot's ".jar.original" file does not match).
#   --chown=1000:1000         make the "app" user (id 1000) the owner so it can read the file.
COPY --from=build --chown=1000:1000 /build/notification-service/target/*.jar /app/app.jar

# From here on (and when the container runs) act as the unprivileged user 1000 ("app") instead of root.
USER 1000:1000

# Default environment variables (can be overridden by docker-compose.yml or Kubernetes without rebuilding):
#   SERVER_PORT   Spring Boot reads this and listens on 9400 (same as server.port in application.yml).
#   TZ            set the container clock zone to UTC; the platform stores and compares all times in UTC.
#   JAVA_OPTS     JVM settings:
#                   -XX:MaxRAMPercentage=75     use at most 75% of the container's memory limit for the Java heap,
#                                               (the JVM then respects Docker/Kubernetes memory limits instead of the whole host).
#                   -XX:+ExitOnOutOfMemoryError  if memory runs out, stop the process so Docker/Kubernetes restarts it
#                                               cleanly, instead of leaving a half-broken service running.
ENV SERVER_PORT=9400 \
    TZ=UTC \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

# Document that the service listens on 9400. (EXPOSE is information only; it does not open the port by itself.
# docker-compose.yml "ports:" or a Kubernetes Service does the actual publishing.)
EXPOSE 9400

# Docker asks "is this container healthy?" by running this command regularly:
#   --interval=15s     check every 15 seconds
#   --timeout=3s       a check that takes longer than 3 seconds counts as failed
#   --start-period=90s do not count failures during the first 90 seconds (Spring Boot needs time to start)
#   --retries=5        after 5 failed checks in a row the container is marked "unhealthy"
# The command calls the Actuator health URL; "curl -f" fails on HTTP errors and "|| exit 1" reports failure to Docker.
# docker-compose uses this result for "depends_on: condition: service_healthy" (start order).
# REQUIREMENT: spring-boot-starter-actuator in the pom, and /actuator/health must be reachable without a token.
HEALTHCHECK --interval=15s --timeout=3s --start-period=90s --retries=5 \
    CMD curl -fs http://localhost:${SERVER_PORT}/actuator/health || exit 1

# The command that starts the service when the container starts.
#   sh -c "..."      run through a shell so $JAVA_OPTS is expanded.
#   exec java ...    "exec" replaces the shell with the Java process, so Java becomes the main process (PID 1) and
#                    receives the stop signal (SIGTERM) directly; this lets Spring shut down gracefully.
#   -jar /app/app.jar  run the Spring Boot jar copied above.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
