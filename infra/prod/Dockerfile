# Production image for NEETIITPro. NOT built or run in the build sandbox (no Docker there): treat as a reviewed draft and
# test it on staging first (docs/DEPLOYMENT.md). Build from the repository root:
#   docker build -f infra/prod/Dockerfile -t neetiitpro:VERSION .
FROM node:22-bookworm-slim AS web
WORKDIR /src/frontend/web
COPY frontend/web/package.json frontend/web/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/web/ ./
RUN npm run build

FROM eclipse-temurin:21-jdk AS api
WORKDIR /src
COPY backend/ backend/
RUN java backend/Build.java

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --home /app neetiitpro
WORKDIR /app
COPY --from=api /src/backend/build/classes /app/classes
COPY --from=api /src/backend/build/lib /app/lib
COPY --from=web /src/frontend/web/dist /app/web
COPY content/seed /app/seed
ENV APP_ENV=production PORT=8080 SEED_DIR=/app/seed WEB_DIST=/app/web SEED_DEMO_USERS=false TZ=UTC
USER neetiitpro
EXPOSE 8080
# bash, not sh: the image's sh (dash) has no /dev/tcp, so the old check could never pass.
HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=5 CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /api/v1/ready HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q '\"ready\":true' <&3"]
# UTC is forced: some hosts report zone names PostgreSQL 16 rejects (see KNOWN_ISSUES).
ENTRYPOINT ["java", "-Duser.timezone=UTC", "-XX:MaxRAMPercentage=75", "-cp", "/app/classes:/app/lib/*", "app.neetiitpro.App"]
