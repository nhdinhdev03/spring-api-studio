<div align="center">

<img src="./docs/assets/social-preview.png" alt="Spring API Studio v0.3.0 Banner" width="100%" />

# ⚡ Spring API Studio

**A drop-in Spring Boot 3 starter that turns `/api-studio` into an IDE-grade API Console, Multi-Role JWT Switcher, Guided Practice Lab, real-time SQL / N+1 Query Profiler, and JUnit 5 CI/CD SQL Regression Gate — with zero external UI or JDBC proxy dependencies.**

[![Version](https://img.shields.io/badge/Version-0.3.0-10B981.svg)](./CHANGELOG.md)
[![Live Playground](https://img.shields.io/badge/Live%20Playground-Try%20Now-38BDF8?logo=githubpages&logoColor=white)](https://nhdinhdev03.github.io/spring-api-studio/)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-orange?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot 3.4](https://img.shields.io/badge/Spring%20Boot-3.4.5-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![License: MIT](https://img.shields.io/badge/License-MIT-10B981.svg)](./LICENSE)

**[Live Playground](https://nhdinhdev03.github.io/spring-api-studio/)** · **[English](./README.md)** · **[Tiếng Việt](./README.vi.md)** · **[Architecture Decisions (ADR-0001)](./docs/adr/0001-architecture-decisions.md)** · **[Dev.to / Daily.dev Launch Kit](./docs/devto-article.md)** · **[Changelog](./CHANGELOG.md)**

</div>

---

## Live Demo in Action (`v0.3.0`)

> **[Launch Interactive Playground →](https://nhdinhdev03.github.io/spring-api-studio/)** *(instant browser sandbox on GitHub Pages — zero server spin-up, 17 routes, 7/7 labs with `Run All`, real HS256 JWTs, `7 → 2 → 1 SQL` Compare, Slow SQL, Batch Insert & `EXPLAIN`)*.
>
> Swagger UI tells you what your API returned. **Spring API Studio tells you it fired 7 SQL queries, pinpoints `Class.java:line`, catches duplicates & OSIV lazy loads, runs read-only `EXPLAIN`, and fails CI before N+1 regressions merge.**

> **Interactive Sandbox vs Real Spring Boot:** The GitHub Pages playground copies the exact starter UI (`index.html`, `app.css`, `app.js`) via CI with zero drift and intercepts `fetch` in-browser for instant evaluation. For real JDBC Proxy, HikariCP, Hibernate N+1, PostgreSQL Testcontainers, and JUnit 5 CI regression gates, run the Maven / Docker quick start below.

![Spring API Studio v0.3.0 Animated Demo](./docs/assets/demo.gif)

---

## Why Spring API Studio?

| Capability | Spring API Studio | Swagger UI | Postman |
| :--- | :---: | :---: | :---: |
| Embedded directly inside Spring Boot (`/api-studio`) | ✅ | ✅ | ❌ |
| Works on Tomcat, Jetty, or Undertow (`spring-webmvc`, no Tomcat lock-in) | ✅ | ✅ | N/A |
| Works without `springdoc-openapi` (native MVC introspection) | ✅ | ❌ | ❌ |
| **CI/CD SQL Regression Gate** (`spring-api-studio-test` JUnit 5 & MockMvc) | ✅ | ❌ | ❌ |
| **Guided interactive Labs** (`StudioScenario` beans / YAML, `Run All`, `captureVars`) | ✅ | ❌ | ⚠️ |
| **Multi-Role JWT Switcher** (`USER` ↔ `ADMIN`, `sessionStorage` tab isolation) | ✅ | ❌ | ⚠️ (scripts) |
| **Bound SQL parameter preview** + PII masking (`INSERT`, predicates, JWT/BCrypt) | ✅ | ❌ | ❌ |
| **Deep SQL Profiler**: N+1, Exact Duplicates, Unbatched DML, OSIV, Row Counts, Tx/Pool | ✅ | ❌ | ❌ |
| **Stack-Trace Source Origin** (`Class.java:line`) & opt-in read-only **`EXPLAIN`** | ✅ | ❌ | ❌ |
| **Side-by-side Trace Compare** (`7 → 1 SQL`, `-85.7%`) + regression detection | ✅ | ❌ | ❌ |
| **Fail-safe Production Guard** (`allow-in-production=false`, strict CSP, SHA-256 `ETag`) | ✅ | ⚠️ | N/A |
| Zero external CDN / Node build / `p6spy` or ByteBuddy proxy deps | ✅ | ⚠️ | ❌ |

---

## 60-Second Quick Start

### Option 1 — Run the Zero-Setup H2 Demo App (Maven)

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio
mvn -DskipTests install && mvn -pl spring-api-studio-demo spring-boot:run
```

> **Note:** Installing to your local Maven repository first (`mvn -DskipTests install`) ensures `spring-api-studio-starter` and `spring-api-studio-test` resolve cleanly on a fresh clone prior to Maven Central publication via the release tag workflow.

#### Optional — Run the Demo Against PostgreSQL

```bash
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/spring_api_studio \
SPRING_DATASOURCE_USERNAME=postgres \
SPRING_DATASOURCE_PASSWORD=postgres \
mvn -pl spring-api-studio-demo spring-boot:run -Dspring-boot.run.profiles=postgres
```

### Option 2 — Run via Docker (1 command)

```bash
docker build -t spring-api-studio-demo .
docker run --rm -p 8080:8080 spring-api-studio-demo
```

The multi-stage image builds a layered Spring Boot JAR on `eclipse-temurin:21-jre-noble`, runs as non-root `UID 10001`, and includes a container `HEALTHCHECK` against `/api-studio/internal/info`.

### Option 3 — Drop Into Your Own Spring Boot 3 Project

Build and install locally until `0.3.0` is published to Maven Central via `.github/workflows/release.yml`:

```bash
mvn -DskipTests install
```

Add the starter (uses `spring-webmvc` — no mandatory Tomcat dependency, works with Tomcat, Jetty, and Undertow) and the optional test-scope SQL regression gate:

```xml
<dependency>
    <groupId>io.github.nhdinhdev03</groupId>
    <artifactId>spring-api-studio-starter</artifactId>
    <version>0.3.0</version>
</dependency>

<dependency>
    <groupId>io.github.nhdinhdev03</groupId>
    <artifactId>spring-api-studio-test</artifactId>
    <version>0.3.0</version>
    <scope>test</scope>
</dependency>
```

> **Using Spring Security?** Permit the Studio UI and internal endpoints **only** in local/dev profiles (never expose `/api-studio/internal/**` anonymously in production):
> ```java
> @Profile({"local", "dev"})
> .requestMatchers("/api-studio", "/api-studio/**").permitAll()
> ```
> Studio also disables its own auto-configuration and returns HTTP `403` whenever an active profile matches `blocked-profiles` (`prod`, `production`, `prd`, tokenized on `[-_.]`) unless `allow-in-production=true`.

---

## 7 Guided Interactive Practice Labs (`Labs` tab)

Open **[http://localhost:8080/api-studio](http://localhost:8080/api-studio)** → switch to **`Labs`** → click **Run** on any step or **Run All** to execute sequentially with live structured assertions and `captureVars` extraction:

| Lab ID | Lab Title | What You Practice | Verified Result |
| :--- | :--- | :--- | :--- |
| `n-plus-one-lab` | **N+1 vs Batched vs JOIN FETCH** | Compare lazy loading, `IN (...)` batching, and `JOIN FETCH` | `7 SQL (⚠ N+1)` → `≤2 SQL` → `1 SQL` (`-85.7%`) |
| `rbac-jwt-lab` | **RBAC, Refresh Rotation & Revocation** | `USER` → `ADMIN` switch, `POST /api/auth/refresh` rotation, logout revoking `jti` & rotated refresh token | `403` → `200` → `200` (rotated) → `401` |
| `slow-sql-lab` | **Slow SQL Detection** | Profile a genuine `>100ms` JDBC query sleeping **once** (`delayMs=135`) across H2/PostgreSQL/MySQL | `⚠ SLOW` badge + bound param `135` (`~135ms`) |
| `validation-errors-lab` | **Validation & RFC 7807 Errors** | Self-authenticating login → Bean Validation errors (`400`) & missing order (`404`) | `ProblemDetail` with `errors` map |
| `pagination-filter-lab` | **Pagination, Filter & Sort** | Public Criteria `Specification` filtering (`category`, `maxPrice`, `q`, `sort`) | `200 OK` · `≤3 SQL` · `PageResponse` |
| `crud-lifecycle-lab` | **Order CRUD, Batch Inserts & Status Machine** | Login → 2-item batch `POST` capturing `{{createdOrderId}}` → `PATCH PAID` → invalid `409` → `DELETE` cleanup | `201` (`BATCH INSERT`) → `200` → `409` → `204` |
| `duplicate-explain-lab` | **Duplicate Exact Query & EXPLAIN Plan** | Trigger identical repeated `SELECT`s and run 1-click read-only `EXPLAIN` | `DUP` badge + index/scan plan inspection |

**Demo Accounts** (BCrypt-hashed):
- **USER:** `alex@springstudio.dev` / `studio123`
- **ADMIN:** `admin@springstudio.dev` / `admin123`

---

## CI/CD SQL Regression Gate (`spring-api-studio-test`)

Catch N+1 queries, duplicate `SELECT`s, OSIV lazy loads, and query-count explosions directly in JUnit 5, `@DataJpaTest` slices, and `MockMvc` tests — with **zero AssertJ dependency**:

### 1. JUnit 5 Annotations & `@DataJpaTest` Slices

`SqlProfilerTestContextCustomizerFactory` automatically registers the pure-JDK `DataSource` proxy inside slice tests such as `@DataJpaTest` and `@JdbcTest` (while preserving auto-configuration in `@SpringBootTest`).

```java
import io.github.nhdinhdev03.apistudio.test.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

@DataJpaTest
class OrderRepositorySqlTest {

    @Autowired OrderRepository orderRepository;

    @Test
    @AssertNoNPlusOne(threshold = 3)
    @MaxSqlQueries(value = 2, selectOnly = true)
    void batchedFetchStaysWithinSqlBudget() {
        SqlProfilerSession.reset(); // separate Arrange setup from Act assertions
        orderRepository.findAllWithItemsOptimized();
    }

    @Test
    @AssertNoDuplicateQueries(threshold = 2)
    @AssertNoOsiv
    @SqlBudget(maxQueries = 3, maxSelects = 2, maxSqlTimeMs = 150,
               allowNPlusOne = false, allowDuplicates = false, allowOsiv = false)
    void orderSummaryRespectsCompositeBudget() {
        orderRepository.findAllWithItemsOptimized();
    }
}
```

### 2. `MockMvc` Fluent Matchers (`StudioMockMvcResultMatchers`)

```java
import static io.github.nhdinhdev03.apistudio.test.StudioMockMvcResultMatchers.sqlTrace;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

mockMvc.perform(get("/api/orders/optimized")
                .header("X-Api-Studio-Trace", "true")
                .header("Authorization", "Bearer " + jwt))
        .andExpect(status().isOk())
        .andExpect(sqlTrace().noNPlusOne())
        .andExpect(sqlTrace().noDuplicateQueries())
        .andExpect(sqlTrace().noOsiv())
        .andExpect(sqlTrace().maxQueries(1))
        .andExpect(sqlTrace().maxSelects(1))
        .andExpect(sqlTrace().maxSqlTimeMs(150));
```

### 3. Programmatic Profiling (`SqlProfilerSession` & `SqlTraceAssert`)

```java
import io.github.nhdinhdev03.apistudio.test.SqlProfilerSession;
import io.github.nhdinhdev03.apistudio.test.SqlTraceAssert;

var result = SqlProfilerSession.capture(() -> orderService.listOptimizedOrders());

SqlTraceAssert.assertThat(result.trace())
        .hasNoNPlusOne()
        .hasNoDuplicateQueries()
        .hasNoOsiv()
        .hasQueryCountAtMost(1)
        .hasSelectCountAtMost(1)
        .hasNoSlowQueries(100)
        .hasTotalSqlTimeAtMost(150.0)
        .hasNoFailedQueries();
```

---

## What's New in `v0.3.0`

### Deep SQL Profiler
- **Stack-Trace Source Origin**: Captures the exact application frame (`Class.java:line`) plus top 5 filtered frames via `StackWalker`, honoring `spring.api-studio.sql-profiler.base-packages`.
- **Exact Duplicate Query Detection (`DUP`)**: Separates identical rendered `SELECT` repeats from distinct-parameter N+1 loops; reports redundant execution count and dedicated `DUP` filter chip / KPI card.
- **Unbatched DML & OSIV Detection**: Flags repeated non-batched DML (`batchSize == 0`, `UNBATCHED_DML`) and lazy-loading queries executed during Jackson/Thymeleaf/MVC serialization (`OSIV_LAZY_LOAD`).
- **Row Counts, Connection Pool & Tx Telemetry**: Wraps `ResultSet` iteration and DML/batch update counts (`rows: N` / `affected: N`, highlighting `>= large-result-threshold`), connection acquisition wait time, and `commit()` / `rollback()` counts.
- **Opt-in Read-Only `EXPLAIN`**: `POST /api-studio/internal/traces/{traceId}/queries/{index}/explain` runs dialect-aware `EXPLAIN` (PostgreSQL, MySQL/MariaDB, H2, SQLite) inside `readOnly=true` (and rolled-back transactions when `explain.analyze=true`), rejecting non-`SELECT`, multi-statement `;`, unbound `?`, and `***REDACTED***` queries.

### Production Fail-Safe & Security
- **Fail-Closed Profile Guard**: `OnApiStudioEnabledCondition` blocks auto-configuration (and `StudioController` returns `403` defense-in-depth) whenever any active profile token (split on `[-_.]`, e.g., `prod-us`, `production-k8s`, `prd_eu`) matches `blocked-profiles`, unless `allow-in-production=true`.
- **Strict CSP & Zero Inline JS**: Configuration JSON is injected inside `<script id="studio-config" type="application/json">` with full `<>&\u2028\u2029` escaping, enabling `script-src 'self'`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, and `Cache-Control: no-store`.
- **SHA-256 Asset Hashing & `ETag`**: Static assets are preloaded once at startup with 12-char SHA-256 `?v=` cache-busting, `ETag` `304 Not Modified`, and 1-year `immutable` caching only on matching hashes.
- **Session & PII Hardening**: JWT/refresh sessions moved from `localStorage` to tab-scoped `sessionStorage`; History recursively redacts `password`/`secret`/`token`/`refreshToken`/`apiKey`; SQL masking now covers positional multi-row `INSERT`, suffixed/quoted/aliased predicates (`=`, `!=`, `<>`, `LIKE`, `ILIKE`, `IN`, `::cast`), JWT/BCrypt/Argon2/Bearer values, and quote-balanced truncation.
- **Auth Failure Header Privacy**: Metric headers (`Duration-Ms`, `Sql-Count`, `Sql-Time-Ms`, `NPlusOne`) are suppressed on `401`/`403` when `suppress-headers-on-auth-failure=true`.
- **Non-Tomcat Starter**: `spring-api-studio-autoconfigure` and `spring-api-studio-starter` depend on `spring-webmvc` instead of `spring-boot-starter-web`, eliminating Tomcat conflicts on Jetty and Undertow.

---

## Custom Guided Labs (`@Bean StudioScenario`)

Define onboarding labs or regression walkthroughs directly in Java (or via `spring.api-studio.scenarios` YAML) with structured `StepAssertions` and `captureVars`:

```java
import io.github.nhdinhdev03.apistudio.model.StudioScenario;
import io.github.nhdinhdev03.apistudio.model.StudioScenario.StepAssertions;
import io.github.nhdinhdev03.apistudio.model.StudioScenario.StudioScenarioStep;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

@Configuration
public class CustomLabsConfig {

    @Bean
    StudioScenario checkoutFlowLab() {
        return new StudioScenario(
                "checkout-flow-lab",
                "Checkout SQL Budget",
                "Transactions",
                "Intermediate",
                "Create a draft order, capture its ID, and verify lookup stays within 1 SQL query.",
                List.of(
                        new StudioScenarioStep(
                                "1. Create order",
                                "POST",
                                "/api/orders",
                                "{\"customerEmail\":\"alex@springstudio.dev\",\"items\":[{\"sku\":\"KEY-MECH-75\",\"productName\":\"Nimbus 75\",\"quantity\":1,\"unitPrice\":129.00}]}",
                                true,
                                "201 Created · capture orderId",
                                new StepAssertions(201, 5, false, false, false, 300L, "id"),
                                Map.of("orderId", "$.id")
                        ),
                        new StudioScenarioStep(
                                "2. Fetch created order",
                                "GET",
                                "/api/orders/{{orderId}}",
                                null,
                                true,
                                "200 OK · 1 SQL · no N+1",
                                new StepAssertions(200, 1, false, false, false, 150L, null),
                                Map.of()
                        )
                )
        );
    }
}
```

---

## Screenshots

| N+1 Alert & Expandable Bound SQL Params | Side-by-Side Trace Compare (`-85.7%`) |
| :---: | :---: |
| ![N+1 Profiler](./docs/assets/screenshot-nplusone.png) | ![Trace Compare](./docs/assets/screenshot-compare.png) |

| Guided Practice Labs & Live Assertions | Multi-Role JWT Switcher (`USER ↔ ADMIN`) |
| :---: | :---: |
| ![Guided Labs](./docs/assets/screenshot-console.png) | ![JWT Switcher](./docs/assets/screenshot-jwt.png) |

<details>
<summary>View Optimized <code>JOIN FETCH</code> (1 SQL) Screenshot</summary>

![Optimized JOIN FETCH](./docs/assets/screenshot-optimized.png)

</details>

---

## Architecture & Decisions

```mermaid
flowchart LR
    UI["Embedded Studio UI (/api-studio)"] -->|"X-Api-Studio-Trace + Bearer JWT"| Filter["StudioTraceFilter"]
    Filter --> MVC["Spring MVC Controller / JPA"]
    MVC --> Proxy["Pure-JDK DataSource / Statement / ResultSet Proxy"]
    Proxy --> DB[("JDBC DB (H2 / PostgreSQL / MySQL / SQLite)")]
    Proxy --> Ctx["ThreadLocal TraceContext (Params + Masking + Origin)"]
    Ctx --> Analyzer["SqlNormalizer + NPlusOneAnalyzer"]
    Analyzer --> Store["Bounded StudioTraceStore (RWLock + LRU)"]
    Store -->|"/internal/traces & /internal/traces/compare"| UI
    Store --> Explain["Opt-in Read-Only SqlExplainService"]
    Scenarios["StudioScenario Beans / YAML"] -->|"/internal/scenarios"| UI
    TestGate["spring-api-studio-test (JUnit 5 / MockMvc)"] --> Analyzer
```

See **[ADR-0001: Architecture Decisions](./docs/adr/0001-architecture-decisions.md)** for trade-offs behind the pure-JDK proxy, zero-build strict-CSP UI, production guardrails, single-pass SQL lexer, and overhead benchmark methodology.

---

## Configuration Reference

All properties live under `spring.api-studio`:

| Property | Default | Description |
| :--- | :--- | :--- |
| `spring.api-studio.enabled` | `true` | Master switch for Studio UI, internal APIs, and tracing filter. |
| `spring.api-studio.path` | `/api-studio` | Base mount path for UI and `/internal/*` endpoints (blank or `/` falls back to `/api-studio`). |
| `spring.api-studio.title` | `Spring API Studio` | Title displayed in the topbar and browser tab. |
| `spring.api-studio.open-api-path` | `/v3/api-docs` | Optional OpenAPI 3 JSON endpoint for schema enrichment. |
| `spring.api-studio.trace-all-requests` | `false` | Trace every HTTP request even without the `X-Api-Studio-Trace` header. |
| `spring.api-studio.allow-in-production` | `false` | Explicit override allowing activation when an active profile matches `blocked-profiles`. |
| `spring.api-studio.blocked-profiles` | `[prod, production, prd]` | Profile tokens (active names split on `[-_.]`) that auto-disable Studio unless overridden. |
| `spring.api-studio.exclude-paths` | `[/actuator/**, /swagger-ui/**, /v3/api-docs/**, /favicon.ico]` | Ant patterns (servlet-relative) excluded from request tracing. |
| `spring.api-studio.max-response-buffer-bytes` | `1048576` | Max bytes buffered on traced responses before switching to streaming pass-through (min `0`). |
| `spring.api-studio.suppress-headers-on-auth-failure` | `true` | Suppress `Duration-Ms`, `Sql-Count`, `Sql-Time-Ms`, and `NPlusOne` headers on `401`/`403`. |
| `spring.api-studio.sql-profiler.enabled` | `true` | Wrap `DataSource` beans for per-request JDBC SQL capture. |
| `spring.api-studio.sql-profiler.capture-parameters` | `true` | Record 1-based bound `PreparedStatement` parameters for inline previews. |
| `spring.api-studio.sql-profiler.mask-sensitive-parameters` | `true` | Redact secrets (`password`, `token`, `secret`, `api_key`, JWT/BCrypt/Argon2/Bearer, etc.). |
| `spring.api-studio.sql-profiler.n-plus-one-threshold` | `3` | Repeated normalized `SELECT` count required to flag N+1 (min `2`). |
| `spring.api-studio.sql-profiler.duplicate-query-threshold` | `2` | Identical rendered `SELECT` count required to flag exact duplicate queries (min `2`). |
| `spring.api-studio.sql-profiler.large-result-threshold` | `500` | Row count threshold highlighting large result sets in UI/diagnostics (min `1`). |
| `spring.api-studio.sql-profiler.slow-query-ms` | `100` | Duration threshold (ms) to flag slow SQL queries (min `1`). |
| `spring.api-studio.sql-profiler.max-traces` | `200` | In-memory ring-buffer capacity for recent traces (min `10`). |
| `spring.api-studio.sql-profiler.max-queries-per-request` | `500` | Max SQL events stored per trace before truncation; total count keeps incrementing (min `10`). |
| `spring.api-studio.sql-profiler.capture-stack-trace` | `true` | Capture application origin frames (`StackWalker`) and detect OSIV lazy loading. |
| `spring.api-studio.sql-profiler.base-packages` | `[]` | Package prefixes prioritized for origin stack frames (auto-inferred when empty). |
| `spring.api-studio.sql-profiler.track-row-count` | `true` | Track `ResultSet` rows fetched and DML/batch affected row counts. |
| `spring.api-studio.sql-profiler.explain.enabled` | `false` | Opt-in switch for the read-only `EXPLAIN` endpoint on recorded `SELECT` queries. |
| `spring.api-studio.sql-profiler.explain.analyze` | `false` | Use `EXPLAIN ANALYZE` inside a rolled-back read-only transaction when supported. |
| `spring.api-studio.sql-profiler.explain.timeout-seconds` | `5` | Query timeout (seconds) applied when executing `EXPLAIN` (min `1`). |
| `spring.api-studio.scenarios` | `[]` | Optional YAML-defined interactive practice labs (supports `assertions` and `capture-vars`). |

---

## Verification & Media Generation

```bash
# Run unit, MockMvc, and Failsafe *IT tests (incl. Testcontainers PostgreSQL when Docker is available) across all 4 modules
mvn -B clean verify

# Regenerate real demo.gif, screenshots & 1280x640 social cover banner (auto-discovers demo JAR & ephemeral port)
python3 scripts/record-demo.py
```

---

## Contributing & License

Contributions are welcome — see [CONTRIBUTING.md](./CONTRIBUTING.md).
Released under the [MIT License](./LICENSE) by **Nguyen Hoang Dinh** ([@nhdinhdev03](https://github.com/nhdinhdev03)).

If **Spring API Studio** helps you catch an N+1 query or onboard teammates faster, consider leaving a ⭐!
