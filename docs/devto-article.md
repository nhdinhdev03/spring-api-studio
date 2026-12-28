---
title: "Swagger UI won't tell you your API just fired 7 SQL queries — so I built Spring API Studio"
published: false
description: "A drop-in Spring Boot 3 starter with an IDE-grade API Console, Auto-JWT Inspector, and real-time SQL / N+1 Query Profiler — zero external UI dependencies."
tags: java, springboot, opensource, webdev
cover_image: https://raw.githubusercontent.com/nhdinhdev03/spring-api-studio/main/docs/assets/social-preview.png
---

**Swagger UI tells you what your API returned.**
It *never* tells you it quietly fired **7 SQL queries** to do it — or makes you copy-paste a JWT token into an Authorize modal for the 14th time today.

So I built **[Spring API Studio](https://github.com/nhdinhdev03/spring-api-studio)**: a lightweight, drop-in Spring Boot 3 starter that turns `/api-studio` into a modern API Console with **Auto-JWT capture** and a **real-time SQL / N+1 Query Profiler**.

![Spring API Studio live demo](https://raw.githubusercontent.com/nhdinhdev03/spring-api-studio/main/docs/assets/demo.gif)

---

### What annoyed me about local API testing

1. **Manual JWT juggling**: Login, copy `accessToken`, open Authorize modal, paste token, forget it expired 20 minutes later.
2. **Blind spots under the hood**: A `200 OK` JSON payload looks healthy while Hibernate silently runs an N+1 loop against your database.
3. **Heavy tooling just to hit `localhost`**: Spinning up a desktop client or maintaining extra JSON collections when Spring MVC *already knows* every route.

---

### What Spring API Studio does out of the box

- **Drop-in `/api-studio` UI** — zero external CDN calls, zero Node build step, Dark & Light IDE themes, `Cmd/Ctrl+K` quick jump.
- **Works with or without `springdoc-openapi`** — introspects `RequestMappingHandlerMapping` natively and enriches docs/examples if `/v3/api-docs` is present.
- **Auto-JWT Manager & Inspector** — catches `accessToken` / `token` / `jwt` from responses automatically, attaches `Authorization: Bearer <token>`, decodes header/payload client-side, and shows a live expiration countdown.
- **Real-Time SQL & N+1 Profiler** — wraps your `DataSource` via pure-JDK dynamic proxies (no P6Spy/ByteBuddy required), normalizes SQL statements, renders a latency waterfall, and flags repeated `SELECT` loops with fix hints (`JOIN FETCH`, `@EntityGraph`, `@BatchSize`).
- **Live Code Snippets** — `cURL`, `HTTPie`, `Fetch`, and `Axios` synced with your active Bearer token and body.

---

### See N+1 → 1 query in 3 clicks

Run the included zero-setup H2 demo:

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio
mvn -pl spring-api-studio-demo spring-boot:run
```

Open `http://localhost:8080/api-studio`:

1. Hit **`POST /api/auth/login`** (`alex@springstudio.dev` / `studio123`) → JWT is captured automatically.
2. Hit **`GET /api/orders/n-plus-one`** → red badge pops up: **`⚠ 7 SQL · N+1 DETECTED`** (1 query for orders + 6 repeated queries on `order_items`).
3. Hit **`GET /api/orders/optimized`** (`JOIN FETCH`) → green badge: **`✓ 1 SQL`**.

---

### Drop it into your own Spring Boot 3 app

```xml
<dependency>
    <groupId>io.github.nhdinhdev03</groupId>
    <artifactId>spring-api-studio-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

*(Install locally via `mvn -DskipTests install` while Maven Central publishing is in progress — disable in production with `spring.api-studio.enabled: false`.)*

---

### How the SQL profiler stays zero-dependency

```text
Request (X-Api-Studio-Trace)
  └─> StudioTraceFilter
        └─> Controller / JPA
              └─> Pure-JDK Dynamic DataSource -> Connection -> Statement Proxy
                    └─> SqlNormalizer + NPlusOneAnalyzer
                          └─> Response Headers + /api-studio/internal/traces/{id}
```

Every `DataSource` bean is wrapped cleanly with `unwrap`/`isWrapperFor` delegation and proper `InvocationTargetException` unwrapping, so your existing HikariCP, H2, PostgreSQL, MySQL, or SQL Server exceptions behave identically.

---

### Try it & share feedback

- GitHub Repo: **[github.com/nhdinhdev03/spring-api-studio](https://github.com/nhdinhdev03/spring-api-studio)**
- MIT Licensed · Java 17+ · Spring Boot 3.4+

If this solves an everyday Spring Boot annoyance for you, a ⭐ on GitHub or feedback on what you'd want in `v0.2.0` (Maven Central, parameter inline preview, WebFlux/R2DBC?) would mean a lot!

---

## Bonus Launch Snippets (remove this section before publishing on Dev.to)

### Daily.dev Squad Post
> Built **Spring API Studio** — a drop-in Spring Boot 3 starter that turns `/api-studio` into an IDE-grade API console with **auto-captured JWT inspection** and a **live N+1 SQL waterfall** (pure JDK proxy, zero CDN deps).
>
> `GET /api/orders/n-plus-one` → `⚠ 7 SQL · N+1 DETECTED`
> `GET /api/orders/optimized` → `✓ 1 SQL (JOIN FETCH)`
>
> Demo + MIT source: https://github.com/nhdinhdev03/spring-api-studio

### Reddit `r/SpringBoot` Post
> **Title:** I built a drop-in Spring Boot 3 starter that adds an IDE-grade API Console, Auto-JWT Inspector & real-time N+1 SQL Profiler at `/api-studio`
>
> Swagger UI is great for docs, but painful for day-to-day testing (especially JWT refresh/copy-paste and spotting accidental N+1 queries).
> I packaged a zero-external-UI-dependency starter (`spring-api-studio`) that wraps `DataSource` with a pure-JDK dynamic proxy, flags repeated normalized `SELECT` loops per request, auto-captures JWTs from login responses, and still works even if `springdoc` isn't installed.
>
> Zero-setup H2 demo (`mvn -pl spring-api-studio-demo spring-boot:run`), MIT license, feedback very welcome: https://github.com/nhdinhdev03/spring-api-studio

### Viblo (Tiếng Việt)
> **Tiêu đề:** Swagger UI không báo bạn vừa bắn 7 câu SQL — Mình làm Spring API Studio (Auto-JWT + Bắt N+1 Query realtime)
>
> Mình tách và nâng cấp giao diện test API nhúng sẵn thành một **Spring Boot 3 Starter** độc lập (`/api-studio`):
> - Tự bắt JWT sau khi login, giải mã header/payload và đếm ngược hạn token ngay trên thanh topbar.
> - Bọc `DataSource` bằng JDK dynamic proxy thuần (không cần P6Spy/ByteBuddy), phát hiện N+1 query ngay trên từng HTTP request kèm waterfall & gợi ý `JOIN FETCH` / `@EntityGraph`.
> - Có sẵn demo H2 chạy 1 lệnh, MIT License: https://github.com/nhdinhdev03/spring-api-studio
