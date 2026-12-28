# Changelog

All notable changes to **Spring API Studio** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.0] - 2026-12-27

### Added
- Multi-module Spring Boot 3.4 starter (`spring-api-studio-autoconfigure`, `spring-api-studio-starter`, `spring-api-studio-demo`).
- Zero-dependency embedded IDE-grade web UI served at `/api-studio` with Dark/Light theme and `Cmd/Ctrl+K` command palette.
- Native Spring MVC endpoint introspection (`RequestMappingHandlerMapping`) with optional OpenAPI 3 enrichment (`/v3/api-docs`).
- **Auto-JWT Manager & Inspector**: automatically captures `accessToken`/`token`/`jwt` and `refreshToken` from JSON responses, decodes header/payload client-side, tracks live expiration countdown, and attaches `Authorization: Bearer <token>`.
- **Real-Time SQL & N+1 Query Profiler**: pure-JDK dynamic `DataSource` proxy (`DataSource` → `Connection` → `Statement`/`PreparedStatement`) with SQL normalization, table extraction, slow-query flagging, and configurable N+1 detection threshold.
- Bounded in-memory trace store with response tracing headers (`X-Api-Studio-Trace-Id`, `X-Api-Studio-Duration-Ms`, `X-Api-Studio-Sql-Count`, `X-Api-Studio-Sql-Time-Ms`, `X-Api-Studio-NPlusOne`).
- Live-synced snippet generators for `cURL`, `HTTPie`, `Fetch`, and `Axios`.
- Zero-setup H2 demo application showcasing JWT auth and side-by-side `GET /api/orders/n-plus-one` vs `GET /api/orders/optimized`.
- GitHub Actions CI workflow (Temurin JDK 17 & 21 matrix) and automated unit + integration test suites.
