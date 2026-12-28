<div align="center">

<img src="./docs/assets/social-preview.png" alt="Spring API Studio v0.2.0 Banner" width="100%" />

# ⚡ Spring API Studio

**A drop-in Spring Boot 3 starter that turns `/api-studio` into an IDE-grade API Console, Multi-Role JWT Switcher, Guided Practice Lab, and real-time SQL / N+1 Query Profiler — with zero external UI dependencies.**

[![Version](https://img.shields.io/badge/Version-0.2.0-10B981.svg)](./CHANGELOG.md)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-orange?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot 3.4](https://img.shields.io/badge/Spring%20Boot-3.4.5-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![License: MIT](https://img.shields.io/badge/License-MIT-10B981.svg)](./LICENSE)

**[English](./README.md)** · **[Tiếng Việt](./README.vi.md)** · **[Dev.to / Daily.dev Launch Kit](./docs/devto-article.md)** · **[Changelog](./CHANGELOG.md)**

</div>

---

## Live Demo in Action (`v0.2.0`)

> Swagger UI tells you what your API returned. **Spring API Studio tells you it just fired 7 SQL queries, shows every bound parameter, and benchmarks your fix side by side.**

![Spring API Studio v0.2.0 Animated Demo](./docs/assets/demo.gif)

---

## Why Spring API Studio?

| Capability | Spring API Studio | Swagger UI | Postman |
| :--- | :---: | :---: | :---: |
| Embedded directly inside Spring Boot (`/api-studio`) | ✅ | ✅ | ❌ |
| Works without `springdoc-openapi` (native MVC introspection) | ✅ | ❌ | ❌ |
| **Guided interactive Labs** (`StudioScenario` beans / YAML) | ✅ | ❌ | ⚠️ |
| **Multi-Role JWT Switcher** (`USER` ↔ `ADMIN`) + live `exp` countdown | ✅ | ❌ | ⚠️ (scripts) |
| **Bound SQL parameter preview** + sensitive value masking | ✅ | ❌ | ❌ |
| **Automatic N+1 & Slow SQL detection** with JPA fix hints | ✅ | ❌ | ❌ |
| **Side-by-side Trace Compare** (`7 → 1 SQL`, `-85.7%`) | ✅ | ❌ | ❌ |
| Persistent **History**, `{{variables}}` & live **Assertions** | ✅ | ❌ | ✅ |
| `cURL`, `HTTPie`, `Fetch`, `Axios` snippets + `Cmd/Ctrl+K` palette | ✅ | ⚠️ (cURL) | ✅ |
| Zero external CDN / Node build / JDBC proxy library deps | ✅ | ⚠️ | ❌ |

---

## 60-Second Quick Start

### Option 1 — Run the Zero-Setup H2 Demo App (Maven)

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio
mvn -pl spring-api-studio-demo spring-boot:run
```

### Option 2 — Run via Docker (1 command)

```bash
docker build -t spring-api-studio-demo .
docker run --rm -p 8080:8080 spring-api-studio-demo
```

Open **[http://localhost:8080/api-studio](http://localhost:8080/api-studio)** and switch to the **Labs** tab in the left sidebar — **6 real-world hands-on scenarios** are ready to run in 1 click:

| Lab | What You Practice | Demo Result |
| :--- | :--- | :--- |
| **N+1 vs Batched vs JOIN FETCH** | Compare lazy loading, `IN (...)` batching, and `JOIN FETCH` | `7 SQL (⚠ N+1)` → `2 SQL` → `1 SQL` (`-85.7%`) |
| **RBAC & JWT Revocation Flow** | Switch `USER` vs `ADMIN` tokens, then revoke `jti` on logout | `403` → `200` → `401` |
| **Slow SQL Detection** | Profile a genuine `>100ms` JDBC query (`STUDIO_SLEEP`) | `⚠ SLOW` badge + bound param `135` |
| **Validation & RFC 7807 Errors** | Bean Validation field errors & missing resource handling | `400` / `404` `ProblemDetail` |
| **Pagination, Filter & Sort** | Public catalog query params (`category`, `maxPrice`, `q`, `sort`) | Structured `PageResponse` |
| **Order CRUD & Status Machine** | `POST` (`INSERT`), `PATCH` (`UPDATE`), invalid transition (`409`) | Live write SQL in waterfall |

**Demo Accounts** (BCrypt-hashed):
- **USER:** `alex@springstudio.dev` / `studio123`
- **ADMIN:** `admin@springstudio.dev` / `admin123`

### Option 3 — Drop Into Your Own Spring Boot 3 Project

```bash
mvn -DskipTests install
```

```xml
<dependency>
    <groupId>io.github.nhdinhdev03</groupId>
    <artifactId>spring-api-studio-starter</artifactId>
    <version>0.2.0</version>
</dependency>
```

> **Using Spring Security?** Permit `/api-studio` in local/dev profiles:
> ```java
> .requestMatchers("/api-studio", "/api-studio/**").permitAll()
> ```

---

## Screenshots (`v0.2.0`)

| N+1 Alert & Expandable Bound SQL Params | Side-by-Side Trace Compare (`-85.7%`) |
| :---: | :---: |
| ![N+1 Profiler](./docs/assets/screenshot-nplusone.png) | ![Trace Compare](./docs/assets/screenshot-compare.png) |

| Guided Practice Labs & Live Assertions | Multi-Role JWT Switcher (`USER ↔ ADMIN`) |
| :---: | :---: |
| ![Guided Labs](./docs/assets/screenshot-console.png) | ![JWT Switcher](./docs/assets/screenshot-jwt.png) |

---

## How It Works

```mermaid
flowchart LR
    UI["Embedded Studio UI (/api-studio)"] -->|"X-Api-Studio-Trace + Bearer JWT"| Filter["StudioTraceFilter"]
    Filter --> MVC["Spring MVC Controller / JPA"]
    MVC --> Proxy["Pure-JDK DataSource / Statement Proxy"]
    Proxy --> DB[("JDBC Database (H2 / PostgreSQL / MySQL / SQL Server)")]
    Proxy --> Ctx["ThreadLocal TraceContext (Params + Masking)"]
    Ctx --> Analyzer["SqlNormalizer + NPlusOneAnalyzer"]
    Analyzer --> Store["Bounded StudioTraceStore"]
    Store -->|"/internal/traces & /internal/traces/compare"| UI
    Scenarios["StudioScenario Beans / YAML"] -->|"/internal/scenarios"| UI
```

---

## Configuration Reference

All properties live under `spring.api-studio`:

| Property | Default | Description |
| :--- | :--- | :--- |
| `spring.api-studio.enabled` | `true` | Master switch for UI, internal APIs, and tracing filter. |
| `spring.api-studio.path` | `/api-studio` | Base mount path for UI and `/internal/*` endpoints. |
| `spring.api-studio.title` | `Spring API Studio` | Title displayed in the topbar and browser tab. |
| `spring.api-studio.open-api-path` | `/v3/api-docs` | Optional OpenAPI 3 JSON endpoint for schema enrichment. |
| `spring.api-studio.trace-all-requests` | `false` | Capture SQL traces on every HTTP request globally. |
| `spring.api-studio.sql-profiler.enabled` | `true` | Wrap `DataSource` beans for JDBC SQL capture. |
| `spring.api-studio.sql-profiler.capture-parameters` | `true` | Record bound `PreparedStatement` parameters for inline previews. |
| `spring.api-studio.sql-profiler.mask-sensitive-parameters` | `true` | Redact values matching `password`, `token`, `secret`, `api_key`, etc. |
| `spring.api-studio.sql-profiler.n-plus-one-threshold` | `3` | Repeated normalized `SELECT` count required to flag N+1 (min `2`). |
| `spring.api-studio.sql-profiler.slow-query-ms` | `100` | Threshold (ms) to flag slow SQL queries. |
| `spring.api-studio.sql-profiler.max-traces` | `200` | In-memory ring buffer size for recent traces. |
| `spring.api-studio.scenarios` | `[]` | Optional YAML-defined interactive practice labs. |

> **Production Warning:** Studio displays a red warning banner whenever `prod` or `production` profile is active. Always disable it outside local/staging environments:
> ```yaml
> spring:
>   api-studio:
>     enabled: false
> ```

---

## Verification & Media Generation

```bash
# Run unit + full Spring Boot integration tests across all 3 modules
mvn -B clean verify

# Regenerate real demo.gif, screenshots & 1280x640 social cover banner
python3 scripts/record-demo.py
```

---

## Contributing & License

Contributions are welcome — see [CONTRIBUTING.md](./CONTRIBUTING.md).
Released under the [MIT License](./LICENSE) by **Nguyen Hoang Dinh** ([@nhdinhdev03](https://github.com/nhdinhdev03)).

If **Spring API Studio** helps you catch an N+1 query or onboard teammates faster, consider leaving a ⭐!
