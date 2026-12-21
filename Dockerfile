# Eclipse Temurin 17 JRE on Alpine Linux, pinned to a specific release so builds are reproducible
# and Dependabot proposes base-image bumps.
# - JRE only: the JAR is built by Gradle in CI (build-and-push-image.yml), outside the image, and
#   nothing at runtime needs JDK tooling. Without jcmd, take a thread dump with
#   `docker exec <container> kill -3 1` (written to the container log) and record JFR with
#   -XX:StartFlightRecording at startup.
# - Alpine: a supported OS that still receives security updates, with a smaller package surface.
# - Runs as the non-root user and group conluz, UID 10001 and GID 10001, set numerically in USER
#   so runtimes can verify non-root without resolving names. The JAR stays owned by root, so the
#   process cannot overwrite its own binary. The only path written at runtime is /tmp (mode 1777),
#   for Tomcat's base and multipart temp directories.
# - TZ=UTC keeps the JVM default zone at UTC, as the previous base image's Etc/UTC did. @Scheduled
#   crons declared without a zone depend on it; without TZ an Alpine image defaults to GMT.
FROM eclipse-temurin:17.0.21.1_2-jre-alpine

ENV TZ=UTC

# gnupg comes with the base image and nothing in the image uses it at runtime: the application runs no external
# process and the ENTRYPOINT runs java directly. Removing it also removes sqlite-libs and its CVEs (#685).
RUN apk del --no-cache gnupg \
    && addgroup -S -g 10001 conluz \
    && adduser -S -D -H -u 10001 -G conluz conluz

# Tries to find a .jar file from within the build/libs directory from the current path.
ARG JAR_FILE=build/libs/conluz-*.jar
# Copy the jar file to the container image, owned by root and world-readable.
COPY --chmod=0444 ${JAR_FILE} /conluz.jar

# Upgrades the base image's Alpine packages, so security fixes land without waiting for an upstream rebuild (#704).
# CACHE_BUST changes on every CI run, so BuildKit rebuilds this layer instead of reusing a cached, outdated one.
ARG CACHE_BUST
RUN apk upgrade --no-cache

USER 10001:10001

# Run the application using the java -jar command.
ENTRYPOINT ["java", "-jar", "/conluz.jar"]
