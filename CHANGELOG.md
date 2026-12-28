# Changelog

All notable changes to **Spring API Studio** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.3.0] - 2026-12-28

### Breaking / Security
- **Fail-Closed Production Guardrails (`allow-in-production=false`)**: `OnApiStudioEnabledCondition` now disables Spring API Studio auto-configuration automatically whenever any active Spring profile matches `spring.api-studio.blocked-profiles` (default `prod`, `production`, `prd`, tokenized on `[-_.]` so names like `prod-us`, `production-k8s`, and `prd_eu` match). `StudioController` also enforces a defense-in-depth HTTP `403` guard. Set `spring.api-studio.allow-in-production=true` to override explicitly.
- **Strict Content Security Policy & Zero Inline JS**: Embedded UI configuration moved from inline JavaScript to `<script id="studio-config" type="application/json">` with `<`, `>`, `&`, `\u2028`, and `\u2029` escaping. Responses now emit `Content-Security-Policy` (`script-src 'self'`), `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, and `Cache-Control: no-store` on HTML and `/internal/*` JSON routes.
- **Non-Tomcat Library Dependencies**: Removed mandatory `spring-boot-starter-web` from `spring-api-studio-autoconfigure` and `spring-api-studio-starter` in favor of `spring-webmvc` (optional in `autoconfigure`), eliminating `Multiple ServletWebServerFactory beans` conflicts on Jetty and Undertow. Applications importing `autoconfigure` directly must supply their own servlet/web dependencies.
- **Tab-Scoped Auth Storage & Redacted History**: Browser JWT/refresh sessions moved from `localStorage` to `sessionStorage`; **Sign out** removes the active session and clears `refreshToken`. History entries recursively redact `password`, `secret`, `token`, `refreshToken`, and `apiKey`.
- **Auth Failure Header Privacy**: Added `spring.api-studio.suppress-headers-on-auth-failure` (default `true`) to suppress `Duration-Ms`, `Sql-Count`, `Sql-Time-Ms`, and `NPlusOne` headers on HTTP `401`/`403` responses.
- **Safe Code Snippet Generation**: Replaced unescaped double-quoted shell interpolation in cURL/HTTPie snippets with POSIX single-quoting, `\r\n` header stripping, `printf '%s'`, safe Fetch JSON/204 handling, and unique CLI trace IDs.
- **Expanded PII Masking**: `StudioTraceContext` masking now covers positional multi-row `INSERT` values, suffixed/quoted/aliased predicates (`=`, `!=`, `<>`, `LIKE`, `ILIKE`, `IN`, `::cast`), fallback detection for JWT/BCrypt/Argon2/Bearer literals, and quote-balanced truncation.
- **Demo Security & Exception Scoping**: Demo `DemoSecurityConfig` changed fallback from `.anyRequest().permitAll()` to `.anyRequest().authenticated()` with UTF-8 RFC 7807 writers; `GlobalExceptionHandler` is scoped to the demo package and returns aggregated `Map<String, List<String>>` field errors plus `400`/`409` handlers.

### Added
- **Interactive Playground on GitHub Pages (`playground/`, `scripts/build-playground.mjs`, `.github/workflows/pages.yml`)**: Zero-drift static browser sandbox copying starter UI assets verbatim with SHA-256 `?v=` cache-busting, strict CSP, Open Graph metadata, and `playground-runtime.js` intercepting `fetch` (real HS256 JWTs, refresh rotation, `jti` revocation, RBAC, in-memory commerce DB, SQL/N+1/DUP analyzer, dialect-aware `EXPLAIN`, all 17 routes, all 7 guided labs, transparent sandbox badge, and `Run Spring Boot ↗` link). Verified by Playwright E2E (`scripts/verify-e2e.py`) and the new `playground-verify` job in `ci.yml`.
- **CI/CD SQL Regression Gate (`spring-api-studio-test` module)**:
  - JUnit 5 annotations: `@AssertNoNPlusOne`, `@MaxSqlQueries`, `@AssertNoDuplicateQueries`, `@AssertNoOsiv`, and composite `@SqlBudget` backed by `SqlProfilerExtension`.
  - `SqlProfilerTestContextCustomizerFactory` (`META-INF/spring.factories`) automatically registers the `DataSource` proxy in `@DataJpaTest` / `@JdbcTest` slices while preserving auto-configuration in `@SpringBootTest`.
  - `StudioMockMvcResultMatchers.sqlTrace()` fluent `ResultMatcher` API (`noNPlusOne`, `maxQueries`, `maxSelects`, `noDuplicateQueries`, `noOsiv`, `maxSqlTimeMs`) with zero hard servlet/webmvc bytecode coupling.
  - Programmatic `SqlProfilerSession` (`capture`, `reset`) and zero-AssertJ `SqlTraceAssert`.
- **Deep SQL Profiler Telemetry**:
  - `SqlOriginResolver` (`StackWalker`) capturing application source origin (`Class.java:line`), top 5 filtered frames, and `OSIV_LAZY_LOAD` detection.
  - Exact duplicate query detection (`DuplicateQueryFinding`, `duplicateQueryCount`, `duplicateExact`) separated from distinct-parameter N+1 loops.
  - `UNBATCHED_DML` loop detection for repeated non-batched write statements (`batchSize == 0`).
  - `ResultSet` fetched row counting and DML/batch affected row counting with `large-result-threshold` diagnostics.
  - Connection acquisition wait timing, acquisition counts, and `commit()` / `rollback()` telemetry.
  - Opt-in read-only `SqlExplainService` (`POST /internal/traces/{traceId}/queries/{index}/explain`) supporting PostgreSQL, MySQL/MariaDB, H2, and SQLite with `readOnly=true`, optional rolled-back `EXPLAIN ANALYZE`, query timeout, and strict query safety validation.
- **New `spring.api-studio.*` Properties & Metadata**: Added `allow-in-production`, `blocked-profiles`, `exclude-paths`, `max-response-buffer-bytes`, `suppress-headers-on-auth-failure`, `sql-profiler.duplicate-query-threshold`, `sql-profiler.large-result-threshold`, `sql-profiler.max-queries-per-request`, `sql-profiler.capture-stack-trace`, `sql-profiler.base-packages`, `sql-profiler.track-row-count`, `sql-profiler.explain.{enabled,analyze,timeout-seconds}`, step `assertions`/`capture-vars`, and `META-INF/additional-spring-configuration-metadata.json`.
- **UI Runner & Profiler Upgrades**: Sequential **Run All** / **Stop** lab runner with progress badges, structured `StepAssertions` evaluation, `captureVars` extraction, 5 KPI cards + telemetry strip, `Dup`/`OSIV`/`Failed` filter chips, `Run EXPLAIN` drawer highlighting full scans vs index scans, `nPlusOneRegressed` indicator in Compare, responsive `1024px`/`768px`/`520px` layouts, full ARIA tab/menu/label semantics, focus trap in Command Palette, `:focus-visible`, and `prefers-reduced-motion`.
- **7 Upgraded Demo Labs & PostgreSQL Profile**: Added `duplicate-explain-lab`, refresh-token rotation in `rbac-jwt-lab`, login prerequisites on auth-protected labs, self-cleaning `POST → PATCH → 409 → DELETE` `crud-lifecycle-lab` with `captureVars`, and `application-postgres.yml` profile.
- **Architecture Decision Records**: Added [`docs/adr/0001-architecture-decisions.md`](./docs/adr/0001-architecture-decisions.md).
- **Async & Streaming Response Support**: Added `BoundedStudioResponseWrapper` and `StudioTraceTaskDecorator` for SSE/large-body pass-through and `@Async` trace propagation.

### Fixed
- **Context-Path & Normalized Route Binding**: Programmatic route registration in `StudioController` under `normalizedPath()` (blank or `/` safely falls back to `/api-studio`); UI, assets, OpenAPI merging, and `StudioTraceFilter` now honor `server.servlet.context-path`.
- **Single-Pass Quote/Comment-Aware SQL Lexer**: Replaced regex normalization in `SqlNormalizer` with a quote/comment-aware tokenizer supporting `''`/`\'`, double quotes, backticks, `[...]` vs `ARRAY[...]`, `$$`/`$tag$`, nested `/* */` comments, `$1` placeholders, `::cast`, `IN` tuples, `VALUES`, writable CTEs, and subquery table extraction.
- **JDBC Proxy Lifecycle & Correctness**: Proxy now preserves public visible interfaces (including `AutoCloseable` for clean HikariCP shutdown), implements `InfrastructureProxy` and `StudioProxyMarker` with `isWrapperFor` double-wrap guards, preserves 1-based parameter indexing across `PreparedStatement`/`CallableStatement` setters, snapshots batch parameters accurately, and clears stale `lastBatchSql`.
- **Composer & Lab Assertion Bugs**: Fixed `{{baseUrl}}` absolute URL handling, `{name:regex}` path variables without altering `{{var}}`, `URLSearchParams` deduplication, bodyless `DELETE` `Content-Type` stripping, concurrent request guarding via `AbortController`, `parseJwt`-verified JWT auto-capture, `5xx`/`3xx` status badge classes, null-safe formatting, literal-safe SQL syntax highlighting, and accurate pass/fail lab step statuses.
- **OpenAPI Merging**: Added cycle protection, `allOf`/`oneOf`/`anyOf`/`enum`/`format`/OAS 3.1 array type handling, parameter merging, and canonical `{var}` deduplication.
- **Demo PostgreSQL Compatibility & Timing**: Replaced nullable JPQL `ProductRepository.search()` with Criteria `Specification` (escaping `\`, `%`, `_`); fixed `slowRevenueReport()` to detect DB dialect and sleep **once** (`~135ms` instead of `4×` per `GROUP BY` row); hardened `DemoJwtService` (`alg`/`typ`/`iss`/`exp`, `split("\\.", -1)`, `SecureRandom` refresh tokens) and added TTL-bounded eviction in `DemoAuthService`.
- **Demo Script Reliability**: `scripts/record-demo.py` now auto-discovers the latest non-original demo JAR and version, supports `--port` (default ephemeral `0`), redirects server logs to a temp file to avoid pipe deadlocks, checks `proc.poll()` while starting, falls back to Playwright Chromium, and targets stable `[data-sc-id][data-sc-idx][data-sc-run="1"]` selectors.

### Changed
- Demo JPA entities switched from `GenerationType.IDENTITY` to `SEQUENCE` (`allocationSize=25`) with Hibernate JDBC batching (`batch_size: 25`), `@Index` annotations on hot columns, and `@Version` optimistic locking on `CustomerOrder`.
- Demo `StudioScenariosConfig` IDs standardized (`n-plus-one-lab`, `rbac-jwt-lab`, `slow-sql-lab`, `validation-errors-lab`, `pagination-filter-lab`, `crud-lifecycle-lab`, `duplicate-explain-lab`).
- Updated `README.md`, `README.vi.md`, `CONTRIBUTING.md`, and `docs/devto-article.md` fresh-clone Quick Start to `mvn -DskipTests install && mvn -pl spring-api-studio-demo spring-boot:run`, and fixed the `devto-article.md` SQL-count vs latency phrasing.

### Performance
- Preloaded `index.html` and static assets once at startup with SHA-256 `ETag` `304` responses and `immutable` caching on matching `?v=` hashes.
- Upgraded `StudioTraceStore` to `ReentrantReadWriteLock` + insertion-ordered `LinkedHashMap` for O(1) insert, update-to-newest, lookup, and eviction.
- Switched UI rendering to delegated event handlers, in-place SQL drawer/tree toggles, idle-paused JWT timer, snippets-only updates on active tab, and a 200 KB plain-text guard in `highlightJson()`.
- Gated JDBC parameter capture on active traces with an eager 160-character cap and moved `SqlOriginResolver` frame walking outside SQL execution timing.

### Build & CI
- Bumped project version to `0.3.0` across all modules and added `spring-api-studio-test`, `maven-enforcer-plugin` (Maven ≥ 3.9, Java ≥ 17), `maven-compiler-plugin` (`-parameters` + explicit `annotationProcessorPaths` for `spring-boot-configuration-processor`), `maven-failsafe-plugin` (`**/*IT.java`), `jacoco-maven-plugin`, reproducible `outputTimestamp`, and JDK 17/21-safe dynamic agent loading flags.
- Added Maven Central Portal `release` profile (`maven-source-plugin`, `maven-javadoc-plugin`, `maven-gpg-plugin`, `central-publishing-maven-plugin`), skipping publish/deploy for `spring-api-studio-demo`, and populated `spring-api-studio-starter` with `META-INF/spring.provides` and `package-info.java`.
- Upgraded `Dockerfile` + new `.dockerignore` (cached `dependency:go-offline`, layered JAR, `eclipse-temurin:21-jre-noble`, non-root `UID 10001`, `HEALTHCHECK`, container JVM memory flags).
- Hardened `.github/workflows/ci.yml` (`permissions`, `concurrency`, `timeout-minutes`, report/JaCoCo uploads, `docker-smoke` job) and added `.github/workflows/release.yml` (tag-triggered Maven Central + GitHub Release) and `.github/dependabot.yml`.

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
