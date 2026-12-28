# Changelog

All notable changes to **Spring API Studio** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.2.0] - 2026-12-28

### Added
- **Bound SQL Parameter Capture & Sensitive Masking**: Pure-JDK `PreparedStatement` proxy now records bound parameter values (`$1`, `$2`, ...), batch sizes (`executeBatch`), and inline SQL previews with automatic redaction of sensitive columns (`password`, `secret`, `token`, `api_key`, `authorization`, `credit_card`).
- **Guided Interactive Labs (`StudioScenario`)**: Register hands-on step-by-step practice scenarios via `spring.api-studio.scenarios` YAML or `@Bean StudioScenario` — exposed at `GET /api-studio/internal/scenarios` and runnable in 1 click from the sidebar **Labs** tab.
- **Side-by-Side Trace Compare**: `GET /api-studio/internal/traces/compare?baseline=&candidate=` and dedicated **Compare** tab showing SQL reduction percentage, SQL time delta, HTTP latency delta, and `N+1 RESOLVED` badge.
- **Multi-Role JWT Session Switcher**: Remembers multiple logged-in accounts (`USER`, `ADMIN`, etc.) in browser storage so developers can switch Bearer roles in 1 click from the topbar popover or JWT Inspector.
- **Request History & Variables**: Persistent `localStorage` request history replay plus `{{variable}}` interpolation in paths, query params, headers, and JSON bodies.
- **Expandable SQL Waterfall & Filter Chips**: Click any SQL row to inspect full formatted SQL, bound parameter pills, normalized pattern, and copyable SQL; filter by `All`, `SELECT`, `Write`, `N+1`, or `Slow`.
- **Live Response Assertions**: Real-time `2xx OK`, `< 200ms`, `No N+1`, and `SQL ≤ 3` checks directly in the Response tab.
- **Production Profile Warning Banner**: Automatically warns inside `/api-studio` when `prod` or `production` profile is active.
- **Real-World Demo Overhaul (`spring-api-studio-demo`)**:
  - BCrypt-hashed `USER` (`alex@springstudio.dev`) and `ADMIN` (`admin@springstudio.dev`) accounts with refresh rotation and `jti` logout revocation.
  - 6 interactive practice labs: N+1 (7 SQL) vs Batched `IN` (2 SQL) vs `JOIN FETCH` (1 SQL), RBAC & JWT Revocation, Slow SQL (`>100ms` via H2 alias), RFC 7807 `ProblemDetail` Validation/404 Errors, Pagination/Filtering/Sorting, and Order CRUD State Machine (`PATCH`/`DELETE`).
  - Multi-stage `Dockerfile` for 1-command containerized launch.

### Fixed
- Filtered `@Hidden` OpenAPI endpoints and internal `/api-studio/**` paths from both native MVC introspection and OpenAPI sidebar merging.
- Excluded unused `UserDetailsServiceAutoConfiguration` in demo app to eliminate generated dev password log noise.

## [0.1.0] - 2026-12-27

### Added
- Multi-module Spring Boot 3.4 starter (`spring-api-studio-autoconfigure`, `spring-api-studio-starter`, `spring-api-studio-demo`).
- Zero-dependency embedded IDE-grade web UI served at `/api-studio` with Dark/Light theme and `Cmd/Ctrl+K` command palette.
- Native Spring MVC endpoint introspection (`RequestMappingHandlerMapping`) with optional OpenAPI 3 enrichment (`/v3/api-docs`).
- Auto-JWT capture, client-side decode, expiry countdown, SQL/N+1 detection, live code snippets, and CI matrix (JDK 17 & 21).
