# One image for the whole application: the Vue SPA is built first and served by Spring Boot
# (SpaWebConfig) next to the API, so browser and API share ONE origin: no CORS, no API URL baked
# into the bundle, and a reverse proxy only needs to forward everything to port 8080.
# The build context is the repository root (docker compose sets it).

# Stage 1: build the SPA
FROM node:24-alpine AS frontend

WORKDIR /app

COPY frontend/package*.json ./
RUN npm ci --legacy-peer-deps

COPY frontend/ .

# Empty = the SPA calls the origin it was loaded from (/api/...). Only set this when the API
# lives on a different origin (then also set CORS_ALLOWED_ORIGINS on the backend).
ARG VITE_API_BASE_URL=
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}

RUN npm run build

# Stage 2: build the backend JAR with the SPA inside
FROM maven:3.9-eclipse-temurin-25-alpine AS builder

# Maven profile of the build: empty = the self-host application, "saas" = the multi-tenant
# application (Spring Security, tenant isolation; docs/architecture/multi-tenancy.md). The two are
# different JARs: the self-host one contains no SaaS code (CI checks it).
ARG MAVEN_PROFILES=

WORKDIR /app

# Copy pom.xml
COPY backend/pom.xml .

# Download dependencies (cached layer). Same profile: the SaaS build has more dependencies.
RUN mvn dependency:go-offline -B ${MAVEN_PROFILES:+-P${MAVEN_PROFILES}}

# Copy source code and the built SPA (served from classpath:/static/)
COPY backend/src ./src
COPY --from=frontend /app/dist ./src/main/resources/static

# Build the application (skip tests for faster build)
RUN mvn package -DskipTests -B ${MAVEN_PROFILES:+-P${MAVEN_PROFILES}}

# Runtime stage
# Temurin 25.0.5.1+2: fixes CVE-2026-114938 ("Java4Shell") to CVE-2026-114947 of the OpenJDK advisory
# of 2026-11-17. Pinned by digest, so a rebuilt tag cannot change the runtime unnoticed.
FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89

# Spring profile the image starts with. A SaaS JAR started WITHOUT the profile "saas" would run in
# the self-host mode, that is without any authentication, so the SaaS image has it built in
# (--build-arg SPRING_PROFILE=saas, together with MAVEN_PROFILES=saas). Empty for self-host.
ARG SPRING_PROFILE=
ENV SPRING_PROFILES_ACTIVE=${SPRING_PROFILE}

# Alpine fixes that are newer than the last build of the base image (Trivy gates the build on them,
# docs/operations/supply-chain.md). `apk upgrade` is what hadolint warns about (DL3017): a pinned
# version would be removed from the repository with the next fix and break the build.
# hadolint ignore=DL3017
RUN apk upgrade --no-cache

WORKDIR /app

# Copy the built JAR from builder stage
COPY --from=builder /app/target/*.jar app.jar

# The released version (release.yml: the tag without "v"); shown under Einstellungen and the base
# of a later update check. Any other build says "dev".
ARG APP_VERSION=dev
ENV BILLERY_APP_VERSION=${APP_VERSION}

RUN addgroup -S -g 1001 app && adduser -S -u 1001 -G app app \
    && mkdir -p /app/uploads /app/logs && chown app:app /app/uploads /app/logs
# Numeric UID/GID so the user resolves on any host (hadolint DL3066)
USER 1001:1001
EXPOSE 8080

# Non-secret defaults only. Database credentials are passed at runtime and never
# added to image metadata (hadolint DL3064).
# TZ: the calendar day the application calls "today" (credit-note and reversal dates, the year of a
# new document number, the overdue, expired and dunning filters). Without it the container runs in
# UTC, and between midnight and 1 a.m. (2 a.m. in summer) German time it would still be yesterday.
# The JVM reads TZ with its own time-zone data, Alpine needs no tzdata for it.
ENV DB_HOST=postgres \
    DB_PORT=5432 \
    DB_NAME=billery \
    FILES_PATH=/app/uploads \
    TZ=Europe/Berlin

# Run the application in headless mode (no display required)
# The heap follows the container's memory limit (mem_limit in Compose): 75 % of it, the rest is for
# metaspace, threads and the PDF renderer. The JVM default would be only 25 %.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Djava.awt.headless=true", "-jar", "app.jar"]
