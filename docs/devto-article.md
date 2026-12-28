---
title: "Swagger UI won't catch your N+1 queries — so I built Spring API Studio v0.3"
published: false
description: "A drop-in Spring Boot 3 starter with a JUnit 5 CI/CD SQL Regression Gate, 7 Guided Practice Labs, Stack-Trace Origin, Duplicate & OSIV detection, read-only EXPLAIN, and Multi-Role JWT Switcher."
tags: java, springboot, opensource, webdev
cover_image: https://raw.githubusercontent.com/nhdinhdev03/spring-api-studio/main/docs/assets/social-preview.png
---

**Swagger UI tells you what your API returned.**
It *never* tells you it quietly fired **7 SQL queries**, which `Class.java:line` triggered them, whether an identical `SELECT` ran twice, or whether your `JOIN FETCH` refactor actually cut SQL queries by **85.7% (7 → 1)**.

Meet **[Spring API Studio v0.3.0](https://github.com/nhdinhdev03/spring-api-studio)** — a drop-in Spring Boot 3 starter that turns `/api-studio` into a modern API Console with **7 interactive practice labs**, a **JUnit 5 CI/CD SQL Regression Gate**, **stack-trace origin & read-only `EXPLAIN`**, **multi-role JWT switching**, and **side-by-side N+1 benchmarking**.

> **[Try the Live Interactive Playground →](https://nhdinhdev03.github.io/spring-api-studio/)** *(zero-setup browser sandbox on GitHub Pages — 17 routes, 7/7 labs, real HS256 JWTs, `7 → 2 → 1 SQL` compare & `EXPLAIN`).*

![Spring API Studio v0.3.0 Demo](https://raw.githubusercontent.com/nhdinhdev03/spring-api-studio/main/docs/assets/demo.gif)

---

### What's new in v0.3.0

1. **CI/CD SQL Regression Gate (`spring-api-studio-test`)**: Fail builds on N+1, duplicate queries, OSIV lazy loads, or SQL-count drift using `@AssertNoNPlusOne`, `@MaxSqlQueries`, `@AssertNoDuplicateQueries`, `@AssertNoOsiv`, `@SqlBudget`, `StudioMockMvcResultMatchers.sqlTrace()`, or `SqlProfilerSession` + zero-AssertJ `SqlTraceAssert`. Works inside `@DataJpaTest` slices automatically.
2. **Deep SQL Profiler**: Stack-trace call-site origin (`Class.java:line`), exact duplicate `SELECT` detection (`DUP`), unbatched DML loop detection (`UNBATCHED_DML`), `OSIV_LAZY_LOAD` alerts, `ResultSet`/DML row counts, connection wait & commit/rollback telemetry, and opt-in read-only `EXPLAIN` (PostgreSQL, MySQL/MariaDB, H2, SQLite).
3. **7 Guided Practice Labs (`StudioScenario`)**: Click **Run** or **Run All** right in the sidebar (`N+1 vs Batched vs JOIN FETCH`, `RBAC, Refresh Rotation & Revocation`, `Slow SQL Detection`, `Validation & RFC 7807 Errors`, `Pagination/Filter/Sort`, self-cleaning `Order CRUD + Batch Inserts + DELETE`, and `Duplicate Exact Query & EXPLAIN Plan`). Register custom onboarding flows via `@Bean StudioScenario` or YAML with `StepAssertions` and `captureVars`.
4. **Production Fail-Safe & Security**: Auto-disables in `prod`/`production`/`prd` profiles (tokenized on `[-_.]`, `allow-in-production=false`), emits strict CSP (`script-src 'self'`), SHA-256 `ETag`/`?v=` asset hashing, tab-scoped `sessionStorage` sessions, recursive History redaction, and expanded `INSERT`/predicate/JWT/BCrypt PII masking.
5. **No Tomcat Lock-in**: Starter depends only on `spring-webmvc`, running cleanly on Tomcat, Jetty, and Undertow.

---

### Try all 7 labs in 60 seconds

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio
mvn -DskipTests install && mvn -pl spring-api-studio-demo spring-boot:run
```

*(Or Docker: `docker build -t spring-api-studio-demo . && docker run --rm -p 8080:8080 spring-api-studio-demo`)*

Open `http://localhost:8080/api-studio` → click **Labs**:
- **USER:** `alex@springstudio.dev` / `studio123`
- **ADMIN:** `admin@springstudio.dev` / `admin123`

Drop it into any Spring Boot 3 app (after `mvn -DskipTests install` until `0.3.0` publishes to Maven Central via the release tag workflow):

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

---

### Zero external UI or proxy bloat

Everything — Dark/Light IDE interface, `Ctrl/Cmd+K` palette, JWT decoder, single-pass quote/comment-aware SQL lexer, N+1/duplicate/OSIV analyzer, pure-JDK `DataSource` proxy, and JUnit 5 test gate — ships with zero CDN calls, zero Node build steps, and zero `p6spy`/ByteBuddy dependencies.

- GitHub: **[github.com/nhdinhdev03/spring-api-studio](https://github.com/nhdinhdev03/spring-api-studio)** (MIT License)
- Architecture Decisions: **[ADR-0001](./adr/0001-architecture-decisions.md)**

What would make `v0.4.0` indispensable in your daily Spring Boot workflow? Spring WebFlux / R2DBC? OpenTelemetry span export? Drop a comment or a ⭐!

---

## Bonus Launch Snippets (remove before publishing on Dev.to)

### Daily.dev Squad Post
> Shipped **Spring API Studio v0.3.0** — a drop-in Spring Boot 3 starter turning `/api-studio` into an interactive lab, deep SQL profiler, and CI/CD regression gate:
> - **`spring-api-studio-test`**: `@AssertNoNPlusOne`, `@MaxSqlQueries`, `@AssertNoDuplicateQueries`, `@AssertNoOsiv`, `@SqlBudget`, `MockMvc` matchers
> - **Deep Profiler**: `Class.java:line` origin, `DUP`, `UNBATCHED_DML`, `OSIV`, row counts, tx/pool telemetry & opt-in read-only `EXPLAIN`
> - **7 Guided Labs** with `Run All`, structured assertions & `captureVars`
> - **Trace Compare**: `7 → 1 SQL (-85.7% SQL queries) · N+1 RESOLVED`
> - Pure-JDK proxy, strict CSP, fail-closed `prod` guard, no Tomcat lock-in
>
> Repo + Demo GIF: https://github.com/nhdinhdev03/spring-api-studio

### Reddit `r/SpringBoot`
> **Title:** Spring API Studio v0.3.0 — Drop-in Spring Boot 3 Starter with JUnit 5 SQL Regression Gate, Stack-Trace Origin, Read-Only EXPLAIN & 7 Guided Labs
>
> v0.3.0 upgrades Spring API Studio from a dev console into a production-safe profiler and CI gate:
> - New `spring-api-studio-test` module: fail JUnit 5 / `@DataJpaTest` / `MockMvc` builds on N+1, duplicate queries, OSIV lazy loads, or SQL budgets (zero AssertJ dep)
> - Pure-JDK `DataSource`/`Statement`/`ResultSet` proxy (preserves `AutoCloseable` & `InfrastructureProxy`, zero `p6spy`/ByteBuddy)
> - Single-pass SQL lexer, stack-trace origin (`Class.java:line`), row counts, connection wait / tx telemetry, and opt-in read-only `EXPLAIN`
> - Fail-closed `prod`/`production`/`prd` guard, strict CSP (`script-src 'self'`), SHA-256 `ETag`/`?v=` caching, `sessionStorage` JWT sessions, non-Tomcat `spring-webmvc` starter
> - 7 self-contained H2/PostgreSQL labs + Dockerfile, MIT licensed: https://github.com/nhdinhdev03/spring-api-studio

### Viblo (Tiếng Việt)
> **Tiêu đề:** Spring API Studio v0.3.0: Cổng kiểm thử hồi quy SQL cho CI/CD (`@AssertNoNPlusOne`), tìm dòng code gây N+1, `EXPLAIN` chỉ-đọc & 7 bài Lab tương tác
>
> Phiên bản **v0.3.0** bổ sung hàng loạt nâng cấp dành cho dự án Spring Boot thực tế:
> - **Module `spring-api-studio-test`**: chặn N+1, query trùng lặp (`DUP`), OSIV lazy-load và vượt giới hạn SQL ngay trong JUnit 5, `@DataJpaTest` và `MockMvc` (không cần AssertJ).
> - **Profiler chuyên sâu**: ghi nhận vị trí `Class.java:line`, đếm số dòng `ResultSet`/DML, theo dõi thời gian chờ kết nối & transaction, và chạy `EXPLAIN` chỉ-đọc (opt-in).
> - **7 bài Lab tương tác** kèm nút `Run All`, `StepAssertions` và `captureVars` (gồm Refresh Rotation, batch `INSERT`/`DELETE` tự dọn dữ liệu, Duplicate Query & `EXPLAIN`).
> - **An toàn Production**: tự khóa ở profile `prod`/`production`/`prd`, strict CSP, SHA-256 `ETag`, `sessionStorage`, tách khỏi Tomcat (`spring-webmvc`).
> - Chạy nhanh: `mvn -DskipTests install && mvn -pl spring-api-studio-demo spring-boot:run`, MIT License: https://github.com/nhdinhdev03/spring-api-studio
