# ADR-0001: Core Architecture Decisions for Spring API Studio v0.3.0

- **Status:** Accepted
- **Date:** 2026-12-28
- **Scope:** `spring-api-studio-autoconfigure`, `spring-api-studio-starter`, `spring-api-studio-test`, `spring-api-studio-demo`

This record summarizes the five core architectural trade-offs behind Spring API Studio `v0.3.0`.

---

## ADR-1: Pure-JDK Dynamic Proxy vs `p6spy` / `datasource-proxy`

### Context
Spring API Studio needs per-request JDBC SQL capture, 1-based bound `PreparedStatement`/`CallableStatement` parameters, batch sizes, `ResultSet`/DML row counts, connection wait timings, commit/rollback counters, and `SQLException` recording — without forcing consumers to adopt extra runtime libraries or breaking Spring/HikariCP lifecycle semantics.

### Decision
Implement `StudioDataSourceProxyPostProcessor` using **pure JDK dynamic proxies** (`java.lang.reflect.Proxy`) wrapping `DataSource`, `Connection`, `Statement`/`PreparedStatement`/`CallableStatement`, and `ResultSet`:
- Preserve every public visible interface implemented by the target (`AutoCloseable`, `Closeable`, `SmartDataSource`, `EmbeddedDatabase`, etc.) so HikariCP pool shutdown hooks continue to fire cleanly on context close.
- Implement Spring's `InfrastructureProxy` (for transparent `equals`/`hashCode` and unwrapping) and internal `StudioProxyMarker` (paired with `Wrapper.isWrapperFor(StudioProxyMarker.class)`) to prevent double-wrapping.
- Unwrap `InvocationTargetException` so driver/Hibernate exceptions propagate unchanged.
- Resolve call-site origin frames (`SqlOriginResolver` via `StackWalker`) **outside** SQL execution timing and gate parameter capture behind an active `StudioTraceContext` with an eager 160-character pre-escape cap.

### Alternatives Considered
- **`p6spy`**: Mature, but adds a transitive runtime JAR, global static configuration/logging files, and heavier formatting overhead.
- **`datasource-proxy` (`net.ttddyy`)**: Clean listener model, but still introduces an external transitive dependency and version-alignment burden across Spring Boot releases while leaving custom origin/OSIV/row-count hooks to us anyway.

### Consequences
- **Pros:** Zero external proxy dependencies; minimal JAR footprint; exact control over `ThreadLocal` context gating, masking, and row-count telemetry; works cleanly in `@DataJpaTest`/`@JdbcTest` slices.
- **Cons:** Must maintain JDBC interface edge cases (`ClassLoader` visibility, batch parameter snapshots, `clearParameters()`, `getConnection()` symmetry) directly and cover them thoroughly in unit/Testcontainers tests.

---

## ADR-2: Zero-Build Embedded UI with Strict CSP & SHA-256 Asset Hashing

### Context
Embedding a developer console inside a Spring Boot starter often drags in Node/npm build chains, external CDN fonts/scripts, or fragile inline `<script>` bootstrap blocks that violate enterprise Content Security Policies (CSP) and serve stale JS/CSS across starter upgrades.

### Decision
Serve hand-crafted vanilla HTML, CSS, and ES2020 JavaScript (`META-INF/spring-api-studio/{index.html,app.css,app.js,favicon.svg}`) directly from `StudioController`:
- Inject runtime configuration via `<script id="studio-config" type="application/json">` with explicit `<`, `>`, `&`, `\u2028`, and `\u2029` escaping instead of executable inline JS.
- Emit strict headers on HTML and `/internal/*` endpoints:
  `Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; object-src 'none'`, plus `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, and `Cache-Control: no-store`.
- Preload `index.html` and static assets once at startup, compute a 12-char SHA-256 hash per asset, substitute `?v=<hash>` in a single pass, respond `304 Not Modified` via `ETag` / `WebRequest.checkNotModified()`, and send `Cache-Control: public, max-age=31536000, immutable` only when `?v=` matches the current hash.
- Register routes programmatically under `ApiStudioProperties.normalizedPath()` so `server.servlet.context-path` and trailing slashes work identically without SpEL quirks.

### Consequences
- **Pros:** Works air-gapped with zero CDN calls and zero Node toolchain; eliminates inline-script XSS surface; prevents stale JS/HTML mismatches after upgrades; avoids repeated classpath reads.
- **Cons:** UI state management and syntax highlighting are maintained in vanilla JS without framework compilation checks (mitigated via modular helpers, `node --check`, and static invariant checks).

---

## ADR-3: Fail-Safe Production Guardrails & Opt-In Read-Only `EXPLAIN`

### Context
Exposing captured SQL, bound parameters, endpoint catalogs, or database execution plans in production poses an unacceptable data-leakage and denial-of-service risk. Earlier versions only displayed a cosmetic warning banner on exact `prod`/`production` profile matches.

### Decision
Adopt **fail-closed defaults** across auto-configuration, HTTP responses, browser storage, and `EXPLAIN`:
- `OnApiStudioEnabledCondition` disables all Studio beans when any active Spring profile matches `spring.api-studio.blocked-profiles` (default `prod`, `production`, `prd`), tokenizing active profiles on `[-_.]` so `prod-us`, `production-k8s`, and `prd_eu` are caught, unless `spring.api-studio.allow-in-production=true` is explicitly set.
- `StudioController` mirrors this check with a defense-in-depth HTTP `403` guard if bypassed or misconfigured.
- Auth failure metric headers (`Duration-Ms`, `Sql-Count`, `Sql-Time-Ms`, `NPlusOne`) are suppressed on `401`/`403` by default (`suppress-headers-on-auth-failure=true`).
- `SqlExplainService` is **disabled by default** (`explain.enabled=false`). When enabled, it only explains captured queries looked up by `(traceId, queryIndex)` in `StudioTraceStore` (never arbitrary user SQL), rejects non-`SELECT` statements, multi-statement `;`, unbound `?`, and `***REDACTED***` parameters, detaches `StudioTraceContextHolder` during execution, enforces `timeoutSeconds`, sets `Connection.setReadOnly(true)`, and wraps `explain.analyze=true` inside a transaction that is always rolled back before restoring connection flags.
- Browser JWT/refresh sessions live in tab-scoped `sessionStorage` instead of `localStorage`, and History recursively redacts secret keys.

### Consequences
- **Pros:** Accidental deployment of a starter dependency to production leaves zero active UI or internal API surface; `EXPLAIN` cannot mutate data or act as an arbitrary SQL execution gadget.
- **Cons:** Teams intentionally running Studio in a staging profile named `staging-prod` must explicitly opt in via `allow-in-production=true` or customize `blocked-profiles`.

---

## ADR-4: Single-Pass Quote/Comment-Aware SQL Lexer vs Regex Normalization

### Context
Regex-based SQL normalizers silently corrupt string literals containing `?` or quotes (`'O''Reilly'`, `'foo -- bar'`), misclassify PostgreSQL `$$...$$`/`$tag$` dollar-quoted strings and `::cast` operators, confuse `[...]` identifiers with `ARRAY[...]`, break on nested `/* ... */` comments, and fail to align `PreparedStatement` placeholder indices for PII masking and inline parameter rendering.

### Decision
Replace regex passes in `SqlNormalizer` with a **single-pass quote/comment-aware lexical scanner** emitting typed tokens (`WHITESPACE`, `LINE_COMMENT`, `BLOCK_COMMENT`, `STRING`, `DOLLAR_STRING`, `IDENTIFIER`, `WORD`, `NUMBER`, `PLACEHOLDER`, `PG_PLACEHOLDER`, `OPERATOR`, `PUNCT`).
- Share the exact same tokenizer across SQL normalization, table/operation extraction (including writable CTEs and subqueries), placeholder position indexing (`findPlaceholderPositions`), `StudioTraceContext` PII masking (`INSERT` columns, predicates, `IN`/`LIKE`/`ILIKE`/`::cast`), inline parameter rendering, and `SqlExplainService` safety validation.

### Consequences
- **Pros:** Predictable linear-time scanning with zero catastrophic regex backtracking; consistent dialect handling across H2, PostgreSQL, MySQL/MariaDB, SQLite, and SQL Server; accurate 1-based parameter alignment even when literals or comments contain `?`.
- **Cons:** Larger self-contained scanner class (~1,000 LOC) compared to a few regexes, requiring dedicated dialect unit tests (offset by avoiding third-party SQL parser dependencies like JSqlParser).

---

## ADR-5: Overhead & Latency Benchmark

### Context
Because `StudioDataSourceProxyPostProcessor` wraps every `DataSource` bean in the application context, the hot path when request tracing is **inactive** (`StudioTraceContextHolder.get() == null`) must introduce negligible CPU and allocation overhead, while active profiling and `SqlNormalizer` must stay bounded under concurrency.

### Decision
Keep the untraced hot path to a single `ThreadLocal` lookup returning `null` (skipping parameter capture, masking, row counting, stack walking, and `SqlNormalizer`), and back `StudioTraceStore` with a `ReentrantReadWriteLock` + insertion-ordered `LinkedHashMap` for O(1) insert, update-to-newest, lookup, and eviction.

### Benchmark Results

Measured during `mvn -B clean verify` via `ProfilerOverheadBenchmarkTest`:

| Benchmark | Workload | Measured Result | Notes |
| :--- | :--- | :--- | :--- |
| **Untraced JDBC Proxy** | 2,000 H2 queries (tracing OFF) | **1.20 µs/query** (`17.27 ms` vs `14.87 ms` direct) | Single `ThreadLocal` lookup returning `null`; zero param/stack allocation |
| **Traced JDBC Proxy** | 2,000 H2 queries (tracing ON) | **75.22 µs/query** (`165.31 ms` total) | Includes param capture, PII masking, row counting, and `StackWalker` origin |
| **`SqlNormalizer` Lexer** | 2,000 iterations on 2,161-char SQL | **5,022 ops/sec** (`398.23 ms` total) | Linear-time single-pass tokenizer; zero regex backtracking |
| **`StudioTraceStore` Ring Buffer** | 32 threads, 6,400 concurrent ops | **35.68 ms** total (`retained=200`) | `ReentrantReadWriteLock` + insertion-ordered `LinkedHashMap` (O(1)) |

- **Environment:** OpenJDK 21.0.13 (compiling with `--release 17`), 4 vCPU, H2 in-memory JDBC, `max-traces=200` ring buffer.
- **Takeaway:** On typical production/untraced endpoints, the proxy adds ~**1.2 µs per query**, keeping hot-path impact negligible while enabling rich per-request SQL diagnostics when `X-Api-Studio-Trace` is sent.
