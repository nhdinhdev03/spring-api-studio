---
title: "Swagger UI won't catch your N+1 queries — so I built Spring API Studio v0.2"
published: false
description: "A drop-in Spring Boot 3 starter with Guided Practice Labs, Multi-Role JWT Switcher, bound SQL parameter previews, and side-by-side N+1 Trace Compare."
tags: java, springboot, opensource, webdev
cover_image: https://raw.githubusercontent.com/nhdinhdev03/spring-api-studio/main/docs/assets/social-preview.png
---

**Swagger UI tells you what your API returned.**
It *never* tells you it quietly fired **7 SQL queries**, which parameter values went into PostgreSQL/H2, or whether your `JOIN FETCH` refactor actually cut latency by 85%.

Meet **[Spring API Studio v0.2.0](https://github.com/nhdinhdev03/spring-api-studio)** — a drop-in Spring Boot 3 starter that turns `/api-studio` into a modern API Console with **6 interactive practice labs**, a **multi-role JWT switcher**, **bound SQL parameter capture**, and **side-by-side N+1 benchmarking**.

![Spring API Studio v0.2.0 Demo](https://raw.githubusercontent.com/nhdinhdev03/spring-api-studio/main/docs/assets/demo.gif)

---

### What's new in v0.2.0

1. **Guided Practice Labs (`StudioScenario`)**: Click **Run** on built-in step-by-step labs right in the sidebar (`N+1 vs Batched vs JOIN FETCH`, `RBAC & JWT Revocation`, `Slow SQL Detection`, `RFC 7807 ProblemDetail`, `Pagination & Filtering`, `Order CRUD State Machine`). Any project can register its own onboarding flows via `@Bean StudioScenario` or YAML.
2. **Bound SQL Params + Auto-Masking**: Pure-JDK `PreparedStatement` proxy captures `$1`, `$2`... for inline previews and automatically masks sensitive values (`password`, `token`, `secret`, `api_key`) as `***REDACTED***`.
3. **Side-by-Side Trace Compare**: Benchmark `GET /api/orders/n-plus-one` (`7 SQL`) vs `GET /api/orders/optimized` (`1 SQL`) directly in the UI → **`-85.7% SQL queries · ✓ N+1 RESOLVED`**.
4. **Multi-Role JWT Switcher**: Keep both `USER` and `ADMIN` tokens captured and flip between them in 1 click to test `403 Forbidden` vs `200 OK` instantly.
5. **Real-World Extras**: Persistent Request History, `{{var}}` interpolation, live Assertions (`2xx`, `< 200ms`, `No N+1`, `SQL ≤ 3`), expandable SQL detail with `Copy SQL` / `Export JSON`, and automatic production profile warning banner.

---

### Try all 6 labs in 60 seconds

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio
mvn -pl spring-api-studio-demo spring-boot:run
```

*(Or Docker: `docker build -t spring-api-studio-demo . && docker run --rm -p 8080:8080 spring-api-studio-demo`)*

Open `http://localhost:8080/api-studio` → click **Labs**:
- **USER:** `alex@springstudio.dev` / `studio123`
- **ADMIN:** `admin@springstudio.dev` / `admin123`

Drop it into any Spring Boot 3 app with 1 dependency (after `mvn -DskipTests install`):

```xml
<dependency>
    <groupId>io.github.nhdinhdev03</groupId>
    <artifactId>spring-api-studio-starter</artifactId>
    <version>0.2.0</version>
</dependency>
```

---

### Zero external UI or proxy bloat

Everything — Dark/Light IDE interface, `Cmd/Ctrl+K` palette, JWT decoder, SQL normalizer, N+1 analyzer, and pure-JDK `DataSource` proxy — ships inside one lightweight starter jar with zero CDN calls and zero P6Spy/ByteBuddy dependencies.

- GitHub: **[github.com/nhdinhdev03/spring-api-studio](https://github.com/nhdinhdev03/spring-api-studio)** (MIT License)

What would make `v0.3.0` indispensable in your daily Spring Boot workflow? Maven Central release? Spring WebFlux / R2DBC? Drop a comment or a ⭐!

---

## Bonus Launch Snippets (remove before publishing on Dev.to)

### Daily.dev Squad Post
> Shipped **Spring API Studio v0.2.0** — a drop-in Spring Boot 3 starter turning `/api-studio` into an interactive lab & profiler:
> - **6 Guided Labs** (N+1 vs Batched vs JOIN FETCH, RBAC + logout revocation, Slow SQL, RFC 7807)
> - **Bound SQL parameter preview** with automatic secret masking (pure-JDK proxy, zero P6Spy)
> - **Side-by-side Trace Compare**: `7 → 1 SQL (-85.7%) · N+1 RESOLVED`
> - **Multi-role JWT Switcher** (`USER ↔ ADMIN` in 1 click)
>
> Repo + Demo GIF: https://github.com/nhdinhdev03/spring-api-studio

### Reddit `r/SpringBoot`
> **Title:** Spring API Studio v0.2.0 — Drop-in Spring Boot 3 Starter with Bound SQL Params, N+1 Trace Compare, Multi-Role JWT Switcher & 6 Guided Practice Labs
>
> Thanks to feedback on the initial prototype, v0.2.0 turns `/api-studio` into a realistic, hands-on dev tool:
> - Click any SQL row to inspect bound `$1/$2` parameters (auto-redacts passwords/tokens)
> - Compare two traces side by side (`7 SQL → 2 SQL Batched → 1 SQL JOIN FETCH`)
> - Switch between `USER` and `ADMIN` JWT sessions in 1 click + real `jti` logout revocation
> - Define custom onboarding `StudioScenario` labs in Java/YAML
> - Zero-setup H2 demo + Dockerfile, MIT licensed: https://github.com/nhdinhdev03/spring-api-studio

### Viblo (Tiếng Việt)
> **Tiêu đề:** Nâng cấp Spring API Studio v0.2: 6 bài Lab thực hành, bắt tham số SQL thật, so sánh N+1 `7 → 1` & đổi quyền `USER ↔ ADMIN` trong 1 click
>
> Ngoài API Console và Auto-JWT ở v0.1, bản **v0.2.0** bổ sung đầy đủ tính năng sát dự án thực tế:
> - **6 bài Lab tương tác** chạy ngay trong sidebar (`N+1 vs Batched vs JOIN FETCH`, `RBAC & JWT Logout`, `Slow SQL >100ms`, `RFC 7807 ProblemDetail`, `Pagination/Sort`, `CRUD State Machine`).
> - **Inline Bound SQL Params**: xem trực tiếp `$1`, `$2` trong query (tự che `password`/`token`/`secret`).
> - **Trace Compare**: đo phần trăm giảm SQL (`-85.7%`, `7 → 1`).
> - **Multi-role JWT Switcher** & lịch sử request lưu `localStorage`.
> - Chạy 1 lệnh Maven hoặc Docker, MIT License: https://github.com/nhdinhdev03/spring-api-studio
