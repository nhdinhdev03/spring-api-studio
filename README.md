<div align="center">

<img src="./docs/assets/social-preview.png" alt="Spring API Studio Banner" width="100%" />

# ⚡ Spring API Studio

**A drop-in Spring Boot 3 starter that turns `/api-studio` into an IDE-grade API Console, Auto-JWT Inspector, and real-time SQL / N+1 Query Profiler — with zero external UI dependencies.**

[![CI](https://github.com/nhdinhdev03/spring-api-studio/actions/workflows/ci.yml/badge.svg)](https://github.com/nhdinhdev03/spring-api-studio/actions/workflows/ci.yml)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-orange?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot 3.4](https://img.shields.io/badge/Spring%20Boot-3.4.5-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![License: MIT](https://img.shields.io/badge/License-MIT-10B981.svg)](./LICENSE)

**[English](./README.md)** · **[Tiếng Việt](./README.vi.md)** · **[Dev.to Article Draft](./docs/devto-article.md)** · **[Contributing](./CONTRIBUTING.md)**

</div>

---

## Live Demo in Action

> Swagger UI tells you what your API returned. **Spring API Studio tells you it just fired 7 SQL queries to do it.**

![Spring API Studio Animated Demo](./docs/assets/demo.gif)

---

## Why Spring API Studio?

| Capability | Spring API Studio | Swagger UI | Postman |
| :--- | :---: | :---: | :---: |
| Embedded directly inside Spring Boot (`/api-studio`) | ✅ | ✅ | ❌ |
| Works without `springdoc-openapi` (native MVC introspection) | ✅ | ❌ | ❌ |
| Auto-captures & attaches Bearer JWT from login responses | ✅ | ❌ (manual paste) | ⚠️ (scripts needed) |
| Live JWT header/payload decode & expiry countdown | ✅ | ❌ | ❌ |
| Real-time per-request SQL waterfall & latency | ✅ | ❌ | ❌ |
| Automatic N+1 query detection with JPA fix hints | ✅ | ❌ | ❌ |
| Live `cURL`, `HTTPie`, `Fetch`, `Axios` snippets | ✅ | ⚠️ (cURL only) | ✅ |
| `Cmd/Ctrl+K` command palette & Dark/Light IDE themes | ✅ | ❌ | ✅ |
| Zero external CDN / Node build / proxy library deps | ✅ | ⚠️ | ❌ |

---

## 60-Second Quick Start

### Option 1 — Run the Zero-Setup H2 Demo App

No database, no Docker, no environment variables required:

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio
mvn -pl spring-api-studio-demo spring-boot:run
```

Open **[http://localhost:8080/api-studio](http://localhost:8080/api-studio)** and try the 3-click walkthrough:
1. Select `POST /api/auth/login` → press **Send** (`alex@springstudio.dev` / `studio123`). Your real HS256 JWT is auto-captured and attached to future calls.
2. Select `GET /api/orders/n-plus-one` → press **Send** → click the **`⚠ 7 SQL · N+1 DETECTED`** pill to inspect 6 repeated `SELECT` queries on `order_items`.
3. Select `GET /api/orders/optimized` → press **Send** → see it drop to **`✓ 1 SQL`** via `JOIN FETCH`.

### Option 2 — Drop Into Your Existing Spring Boot 3 Project

Install locally while Maven Central publishing is on the roadmap:

```bash
mvn -DskipTests install
```

Then add one starter dependency:

```xml
<dependency>
    <groupId>io.github.nhdinhdev03</groupId>
    <artifactId>spring-api-studio-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

Start your app and visit `http://localhost:8080/api-studio`.

> **Using Spring Security?** Permit the Studio path in your `dev` / `local` `SecurityFilterChain`:
> ```java
> .requestMatchers("/api-studio", "/api-studio/**").permitAll()
> ```

---

## Screenshots

| N+1 Query Alert & SQL Waterfall | Optimized `JOIN FETCH` (1 SQL) |
| :---: | :---: |
| ![N+1 Profiler](./docs/assets/screenshot-nplusone.png) | ![Optimized Query](./docs/assets/screenshot-optimized.png) |

| API Console & Auto-Captured JWT | Live JWT Inspector & Countdown |
| :---: | :---: |
| ![API Console](./docs/assets/screenshot-console.png) | ![JWT Inspector](./docs/assets/screenshot-jwt.png) |

---

## How It Works

```mermaid
flowchart LR
    UI["Embedded Studio UI (/api-studio)"] -->|"X-Api-Studio-Trace + Bearer JWT"| Filter["StudioTraceFilter"]
    Filter --> MVC["Spring MVC Controller / JPA"]
    MVC --> Proxy["Pure-JDK DataSource Proxy"]
    Proxy --> DB[("JDBC Database (H2 / PostgreSQL / MySQL / SQL Server)")]
    Proxy --> Ctx["ThreadLocal TraceContext"]
    Ctx --> Analyzer["SqlNormalizer + NPlusOneAnalyzer"]
    Analyzer --> Store["Bounded StudioTraceStore"]
    Filter -->|"X-Api-Studio-Sql-Count & NPlusOne headers"| UI
    Store -->|"/api-studio/internal/traces/{id}"| UI
```

1. **`StudioDataSourceProxyPostProcessor`** wraps any `javax.sql.DataSource` bean using pure JDK dynamic proxies (`DataSource` → `Connection` → `Statement` / `PreparedStatement`) — no P6Spy, ByteBuddy, or datasource-proxy required.
2. **`StudioTraceFilter`** activates SQL capture when `X-Api-Studio-Trace` is present (or globally when `trace-all-requests: true`) and emits summary headers (`X-Api-Studio-Trace-Id`, `X-Api-Studio-Duration-Ms`, `X-Api-Studio-Sql-Count`, `X-Api-Studio-Sql-Time-Ms`, `X-Api-Studio-NPlusOne`).
3. **`SqlNormalizer` & `NPlusOneAnalyzer`** strip comments/literals, collapse `IN (?, ?, ...)` lists, extract table names, flag slow queries, and raise actionable N+1 findings (`JOIN FETCH`, `@EntityGraph`, `@BatchSize`).
4. **`StudioEndpointIntrospector`** scans Spring MVC's `RequestMappingHandlerMapping` natively, then optionally enriches descriptions, tags, security locks, and request examples from `/v3/api-docs`.

---

## Configuration Reference

All properties live under `spring.api-studio`:

| Property | Default | Description |
| :--- | :--- | :--- |
| `spring.api-studio.enabled` | `true` | Master switch for Studio UI, internal APIs, and tracing filter. |
| `spring.api-studio.path` | `/api-studio` | Base mount path for UI and `/internal/*` endpoints. |
| `spring.api-studio.title` | `Spring API Studio` | Title displayed in the topbar and browser tab. |
| `spring.api-studio.open-api-path` | `/v3/api-docs` | Optional OpenAPI 3 JSON endpoint for schema enrichment. |
| `spring.api-studio.trace-all-requests` | `false` | Capture SQL traces on every request even without `X-Api-Studio-Trace`. |
| `spring.api-studio.sql-profiler.enabled` | `true` | Wrap `DataSource` beans for JDBC SQL capture. |
| `spring.api-studio.sql-profiler.n-plus-one-threshold` | `3` | Repeated normalized `SELECT` count required to flag N+1 (min `2`). |
| `spring.api-studio.sql-profiler.slow-query-ms` | `100` | Duration threshold (ms) to highlight slow queries. |
| `spring.api-studio.sql-profiler.max-traces` | `200` | Bounded in-memory ring-buffer capacity for recent traces. |

> **Recommended for Production:** Disable Studio outside local/staging profiles:
> ```yaml
> spring:
>   api-studio:
>     enabled: false
> ```

---

## Project Structure

```text
spring-api-studio/
├── spring-api-studio-autoconfigure/   # Auto-config, JDBC proxy, N+1 analyzer, MVC introspector, embedded UI
│   └── src/main/resources/META-INF/spring-api-studio/
│       ├── index.html                 # Zero-CDN 3-pane IDE layout
│       ├── app.css                    # Dark & Light IDE design system
│       ├── app.js                     # Auto-JWT, SQL waterfall, snippets, Cmd+K palette
│       └── favicon.svg
├── spring-api-studio-starter/         # Single drop-in Maven starter dependency
├── spring-api-studio-demo/            # Zero-setup H2 + JPA + Security + OpenAPI demo app
├── scripts/record-demo.py             # Playwright + Pillow generator for GIF, screenshots & cover
├── docs/
│   ├── assets/                        # Real demo.gif, screenshots & 1280x640 social banner
│   └── devto-article.md               # Ready-to-publish Dev.to / Daily.dev launch kit
└── .github/workflows/ci.yml           # JDK 17 & 21 matrix CI
```

---

## Running Tests & Regenerating Media

```bash
# Run unit + full Spring Boot integration tests across all 3 modules
mvn -B clean verify

# Optional: regenerate demo.gif, screenshots & social-preview.png
python3 scripts/record-demo.py
```

---

## Roadmap

- [ ] Publish artifacts to **Maven Central** & Gradle plugin snippet.
- [ ] Request history persistence & exportable Postman / OpenAPI collections.
- [ ] Bound parameter capture (`?` inline preview) toggle for Hibernate/JDBC debugging.
- [ ] Response diff viewer to compare `n-plus-one` vs `optimized` latency side by side.
- [ ] Spring WebFlux (R2DBC) support exploration.

---

## Contributing & License

Contributions are welcome — see [CONTRIBUTING.md](./CONTRIBUTING.md) to get started.
Released under the [MIT License](./LICENSE) by **Nguyen Hoang Dinh** ([@nhdinhdev03](https://github.com/nhdinhdev03)).

If **Spring API Studio** saves you from an N+1 query bug, consider giving it a ⭐ on GitHub!
