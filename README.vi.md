<div align="center">

<img src="./docs/assets/social-preview.png" alt="Spring API Studio v0.3.0 Banner" width="100%" />

# ⚡ Spring API Studio

**Spring Boot 3 Starter cắm-là-chạy: biến `/api-studio` thành API Console chuẩn IDE tích hợp 7 Guided Labs, Multi-Role JWT Switcher, SQL / N+1 / Duplicate / OSIV Profiler chuyên sâu, `EXPLAIN` chỉ-đọc và cổng kiểm thử hồi quy SQL cho CI/CD (`spring-api-studio-test`) — không phụ thuộc thư viện UI hay JDBC proxy bên ngoài.**

[![Version](https://img.shields.io/badge/Version-0.3.0-10B981.svg)](./CHANGELOG.md)
[![Live Playground](https://img.shields.io/badge/Live%20Playground-D%C3%B9ng%20th%E1%BB%AD%20ngay-38BDF8?logo=githubpages&logoColor=white)](https://nhdinhdev03.github.io/spring-api-studio/)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-orange?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot 3.4](https://img.shields.io/badge/Spring%20Boot-3.4.5-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![License: MIT](https://img.shields.io/badge/License-MIT-10B981.svg)](./LICENSE)

**[Live Playground](https://nhdinhdev03.github.io/spring-api-studio/)** · **[English](./README.md)** · **[Tiếng Việt](./README.vi.md)** · **[Quyết định kiến trúc (ADR-0001)](./docs/adr/0001-architecture-decisions.md)** · **[Bộ bài viết Dev.to / Daily.dev](./docs/devto-article.md)** · **[Changelog](./CHANGELOG.md)**

</div>

---

## Demo trực tiếp (`v0.3.0`)

> **[Mở Interactive Playground →](https://nhdinhdev03.github.io/spring-api-studio/)** *(dùng thử tức thì trên GitHub Pages trong 3 giây — đủ 17 Routes, 7/7 Labs bấm `Run All`, JWT HS256 thật, Compare `7 → 2 → 1 SQL`, Slow SQL, Batch Insert & `EXPLAIN`)*.
>
> Swagger UI chỉ cho bạn biết API trả về JSON gì. **Spring API Studio chỉ thẳng 7 câu SQL, vị trí `Class.java:line`, bắt truy vấn trùng lặp & OSIV lazy-load, chạy `EXPLAIN` an toàn và đánh trượt CI ngay khi phát sinh lỗi N+1.**

> **Phân biệt Interactive Sandbox & Spring Boot thật:** Bản GitHub Pages tự động sao chép nguyên bản giao diện starter (`index.html`, `app.css`, `app.js`) qua GitHub Actions và chặn `fetch` ngay trong trình duyệt để tải `< 100ms`, không bao giờ ngủ server. Để kiểm thử hiệu năng thật của JDBC Proxy, HikariCP, Hibernate N+1, PostgreSQL Testcontainers và cổng CI `spring-api-studio-test`, hãy chạy bằng Maven / Docker bên dưới.

![Spring API Studio v0.3.0 Demo](./docs/assets/demo.gif)

---

## Khởi động nhanh trong 60 giây

### Cách 1 — Chạy ứng dụng demo H2 không cần cài DB (Maven)

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio
mvn -DskipTests install && mvn -pl spring-api-studio-demo spring-boot:run
```

> **Lưu ý:** Cần chạy `mvn -DskipTests install` trước để cài `spring-api-studio-starter` và `spring-api-studio-test` vào kho Maven local (`~/.m2`) khi clone mới (trước khi bản `0.3.0` được phát hành lên Maven Central qua release tag workflow).

#### Tùy chọn — Chạy demo với PostgreSQL

```bash
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/spring_api_studio \
SPRING_DATASOURCE_USERNAME=postgres \
SPRING_DATASOURCE_PASSWORD=postgres \
mvn -pl spring-api-studio-demo spring-boot:run -Dspring-boot.run.profiles=postgres
```

### Cách 2 — Chạy bằng Docker (1 lệnh)

```bash
docker build -t spring-api-studio-demo .
docker run --rm -p 8080:8080 spring-api-studio-demo
```

Image multi-stage dùng layered JAR trên `eclipse-temurin:21-jre-noble`, chạy non-root `UID 10001` và tích hợp sẵn `HEALTHCHECK` vào `/api-studio/internal/info`.

### Cách 3 — Tích hợp vào dự án Spring Boot 3 có sẵn

Cài đặt local trước (cho đến khi bản `0.3.0` lên Maven Central qua `.github/workflows/release.yml`):

```bash
mvn -DskipTests install
```

Starter chỉ phụ thuộc `spring-webmvc` (không kéo Tomcat — chạy mượt trên Tomcat, Jetty và Undertow):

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

> **Lưu ý Spring Security:** chỉ mở `/api-studio` và `/api-studio/**` trong profile local/dev (không bao giờ mở công khai `/api-studio/internal/**` trên production):
> ```java
> @Profile({"local", "dev"})
> .requestMatchers("/api-studio", "/api-studio/**").permitAll()
> ```
> Studio tự động tắt toàn bộ auto-configuration và trả `403` (defense-in-depth) khi profile active khớp `blocked-profiles` (`prod`, `production`, `prd` tách theo `[-_.]`), trừ khi chủ động đặt `allow-in-production=true`.

---

## 7 bài Lab thực hành có sẵn (`Labs` tab)

Mở **[http://localhost:8080/api-studio](http://localhost:8080/api-studio)** → chọn tab **`Labs`** → bấm **Run** từng bước hoặc **Run All** để chạy tuần tự kèm assertion tự động và trích xuất biến `captureVars`:

| Mã Lab (`id`) | Tên bài Lab | Kỹ năng thực hành thực tế | Kết quả nhìn thấy ngay |
| :--- | :--- | :--- | :--- |
| `n-plus-one-lab` | **N+1 vs Batched vs JOIN FETCH** | So sánh Lazy Loading, truy vấn `IN (...)` và `JOIN FETCH` | `7 SQL (⚠ N+1)` → `≤2 SQL` → `1 SQL` (`-85.7%`) |
| `rbac-jwt-lab` | **RBAC, Refresh Rotation & Revocation** | Chuyển đổi `USER` ↔ `ADMIN`, xoay token qua `POST /api/auth/refresh`, đăng xuất thu hồi `jti` & refresh token đã xoay | `403` → `200` → `200` (xoay token) → `401` |
| `slow-sql-lab` | **Slow SQL Detection** | Bắt query JDBC chậm thật (`>100ms`), sleep **đúng 1 lần** (`delayMs=135`) trên H2/PostgreSQL/MySQL | Badge `⚠ SLOW` + bound param `135` (`~135ms`) |
| `validation-errors-lab` | **Validation & RFC 7807 Errors** | Tự đăng nhập → Bean Validation (`400`) & lỗi không tìm thấy (`404`) | `ProblemDetail` có map `errors` |
| `pagination-filter-lab` | **Pagination, Filter & Sort** | Lọc công khai bằng Criteria `Specification` (`category`, `maxPrice`, `q`, `sort`) | `200 OK` · `≤3 SQL` · `PageResponse` |
| `crud-lifecycle-lab` | **Order CRUD, Batch Inserts & Status Machine** | Login → `POST` 2 món (`BATCH INSERT`) lưu `{{createdOrderId}}` → `PATCH PAID` → thử rollback sai (`409`) → `DELETE` dọn sạch | `201` → `200` → `409` → `204` |
| `duplicate-explain-lab` | **Duplicate Exact Query & EXPLAIN Plan** | Tạo truy vấn `SELECT` trùng lặp y hệt và bấm xem execution plan bằng `EXPLAIN` chỉ-đọc | Badge `DUP` + kế hoạch dùng index / full scan |

**Tài khoản mẫu** (mã hóa BCrypt thật):
- **USER:** `alex@springstudio.dev` / `studio123`
- **ADMIN:** `admin@springstudio.dev` / `admin123`

---

## Cổng kiểm thử hồi quy SQL cho CI/CD (`spring-api-studio-test`)

Bắt lỗi N+1, truy vấn trùng lặp (`DUP`), OSIV lazy-load và vượt ngân sách SQL ngay trong JUnit 5, `@DataJpaTest` và `MockMvc` — **không phụ thuộc AssertJ**:

### 1. Annotation JUnit 5 & `@DataJpaTest` Slice

`SqlProfilerTestContextCustomizerFactory` tự gắn pure-JDK `DataSource` proxy cho các bài test slice như `@DataJpaTest` / `@JdbcTest` (và giữ nguyên bean auto-configuration khi chạy `@SpringBootTest`).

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
        SqlProfilerSession.reset(); // tách dữ liệu Arrange khỏi phần đo Act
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

### 3. Đo & Assert trực tiếp bằng code (`SqlProfilerSession` & `SqlTraceAssert`)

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

## Điểm mới nổi bật ở `v0.3.0`

- **Profiler SQL chuyên sâu**:
  - **Stack-Trace Source Origin**: Ghi nhận dòng code gọi SQL (`Class.java:line`) cùng tối đa 5 frame ứng dụng qua `StackWalker`.
  - **Phát hiện truy vấn trùng lặp (`DUP`)**: Tách biệt truy vấn `SELECT` y hệt nhau (cùng tham số) với mẫu N+1 (khác tham số).
  - **Phát hiện Unbatched DML & OSIV**: Cảnh báo vòng lặp ghi không gom batch (`UNBATCHED_DML`) và lazy-load phát sinh khi serialize JSON/View (`OSIV_LAZY_LOAD`).
  - **Row Count & Telemetry kết nối/transaction**: Đếm số dòng `ResultSet` đọc ra và số dòng DML bị ảnh hưởng, thời gian chờ `getConnection()`, số lần `commit()` / `rollback()`.
  - **Opt-in Read-Only `EXPLAIN`**: Hỗ trợ PostgreSQL, MySQL/MariaDB, H2, SQLite với `readOnly=true`, tự rollback khi `explain.analyze=true`, chặn câu không phải `SELECT`, multi-statement `;`, dấu `?` chưa bind hoặc `***REDACTED***`.
- **An toàn Production & Bảo mật**:
  - Tự động khóa (`allow-in-production=false`) khi profile chứa token `prod` / `production` / `prd` (tách theo `[-_.]`).
  - **Strict CSP** (`script-src 'self'`, config JSON nằm trong `<script type="application/json">`), header `nosniff` / `DENY` / `no-referrer` / `no-store`.
  - Cache-busting bằng **SHA-256 `ETag` & `?v=`** (`immutable` 1 năm khi khớp hash).
  - Phiên JWT lưu theo tab bằng `sessionStorage`, History tự động che `password`/`secret`/`token`/`refreshToken`/`apiKey`; masking SQL hỗ trợ `INSERT`, điều kiện predicate (`=`/`!=`/`<>`/`LIKE`/`ILIKE`/`IN`/`::cast`) và mẫu JWT/BCrypt/Argon2/Bearer.
  - Starter tách khỏi Tomcat (`spring-webmvc`).
- **Tự định nghĩa biến `{{baseUrl}}` & `captureVars`**: Hỗ trợ đầy đủ URL tuyệt đối `{{baseUrl}}`, `server.servlet.context-path`, regex path variable `{id:[0-9]+}`, và nút **Run All** cho Labs.

---

## Tạo bài Lab riêng (`@Bean StudioScenario`)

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
                "Tạo đơn hàng, trích xuất orderId và xác minh bước đọc chỉ tốn 1 câu SQL.",
                List.of(
                        new StudioScenarioStep(
                                "1. Tạo đơn hàng",
                                "POST",
                                "/api/orders",
                                "{\"customerEmail\":\"alex@springstudio.dev\",\"items\":[{\"sku\":\"KEY-MECH-75\",\"productName\":\"Nimbus 75\",\"quantity\":1,\"unitPrice\":129.00}]}",
                                true,
                                "201 Created · lưu orderId",
                                new StepAssertions(201, 5, false, false, false, 300L, "id"),
                                Map.of("orderId", "$.id")
                        ),
                        new StudioScenarioStep(
                                "2. Đọc đơn hàng vừa tạo",
                                "GET",
                                "/api/orders/{{orderId}}",
                                null,
                                true,
                                "200 OK · 1 SQL · không N+1",
                                new StepAssertions(200, 1, false, false, false, 150L, null),
                                Map.of()
                        )
                )
        );
    }
}
```

---

## Ảnh chụp màn hình

| Cảnh báo N+1 & Tham số SQL thực tế | So sánh Trước / Sau (`-85.7% SQL`) |
| :---: | :---: |
| ![N+1 Profiler](./docs/assets/screenshot-nplusone.png) | ![Trace Compare](./docs/assets/screenshot-compare.png) |

| Guided Practice Labs & Assertions | Multi-Role JWT Switcher (`USER ↔ ADMIN`) |
| :---: | :---: |
| ![Guided Labs](./docs/assets/screenshot-console.png) | ![JWT Switcher](./docs/assets/screenshot-jwt.png) |

<details>
<summary>Xem ảnh tối ưu <code>JOIN FETCH</code> (1 SQL)</summary>

![Optimized JOIN FETCH](./docs/assets/screenshot-optimized.png)

</details>

---

## Tài liệu cấu hình đầy đủ (`spring.api-studio.*`)

| Thuộc tính | Mặc định | Mô tả |
| :--- | :--- | :--- |
| `spring.api-studio.enabled` | `true` | Công tắc tổng bật/tắt UI, API nội bộ và filter tracing. |
| `spring.api-studio.path` | `/api-studio` | Đường dẫn gốc gắn UI và `/internal/*` (trống hoặc `/` tự về `/api-studio`). |
| `spring.api-studio.title` | `Spring API Studio` | Tiêu đề hiển thị trên topbar và tab trình duyệt. |
| `spring.api-studio.open-api-path` | `/v3/api-docs` | Endpoint OpenAPI 3 JSON tùy chọn để bổ sung schema. |
| `spring.api-studio.trace-all-requests` | `false` | Ghi trace SQL cho mọi HTTP request dù không gửi header `X-Api-Studio-Trace`. |
| `spring.api-studio.allow-in-production` | `false` | Cho phép bật cưỡng bức khi profile active khớp `blocked-profiles`. |
| `spring.api-studio.blocked-profiles` | `[prod, production, prd]` | Danh sách token profile (tách theo `[-_.]`) tự động vô hiệu hóa Studio. |
| `spring.api-studio.exclude-paths` | `[/actuator/**, /swagger-ui/**, /v3/api-docs/**, /favicon.ico]` | Các Ant pattern (tính sau context-path) bỏ qua khỏi tracing. |
| `spring.api-studio.max-response-buffer-bytes` | `1048576` | Dung lượng tối đa buffer response khi trace trước khi chuyển sang pass-through stream (tối thiểu `0`). |
| `spring.api-studio.suppress-headers-on-auth-failure` | `true` | Ẩn header `Duration-Ms`, `Sql-Count`, `Sql-Time-Ms`, `NPlusOne` trên phản hồi `401`/`403`. |
| `spring.api-studio.sql-profiler.enabled` | `true` | Bọc `DataSource` bean để bắt SQL JDBC theo request. |
| `spring.api-studio.sql-profiler.capture-parameters` | `true` | Ghi tham số bind 1-based của `PreparedStatement` để xem inline. |
| `spring.api-studio.sql-profiler.mask-sensitive-parameters` | `true` | Che thông tin nhạy cảm (`password`, `token`, `secret`, `api_key`, JWT/BCrypt/Argon2/Bearer...). |
| `spring.api-studio.sql-profiler.n-plus-one-threshold` | `3` | Số lần lặp `SELECT` chuẩn hóa tối thiểu để báo N+1 (tối thiểu `2`). |
| `spring.api-studio.sql-profiler.duplicate-query-threshold` | `2` | Số lần lặp `SELECT` giống hệt tối thiểu để báo duplicate (tối thiểu `2`). |
| `spring.api-studio.sql-profiler.large-result-threshold` | `500` | Ngưỡng số dòng cảnh báo result set lớn trên UI/chẩn đoán (tối thiểu `1`). |
| `spring.api-studio.sql-profiler.slow-query-ms` | `100` | Ngưỡng thời gian (ms) gắn nhãn query chậm (tối thiểu `1`). |
| `spring.api-studio.sql-profiler.max-traces` | `200` | Giới hạn bộ đệm trace gần nhất lưu trong RAM (tối thiểu `10`). |
| `spring.api-studio.sql-profiler.max-queries-per-request` | `500` | Giới hạn sự kiện SQL lưu mỗi trace trước khi cắt gọn; bộ đếm tổng vẫn giữ chính xác (tối thiểu `10`). |
| `spring.api-studio.sql-profiler.capture-stack-trace` | `true` | Ghi frame mã nguồn ứng dụng (`StackWalker`) và phát hiện OSIV lazy-load. |
| `spring.api-studio.sql-profiler.base-packages` | `[]` | Prefix package ưu tiên khi tìm frame ứng dụng (tự suy luận nếu để trống). |
| `spring.api-studio.sql-profiler.track-row-count` | `true` | Theo dõi số dòng đọc từ `ResultSet` và số dòng bị tác động bởi DML/batch. |
| `spring.api-studio.sql-profiler.explain.enabled` | `false` | Bật opt-in endpoint `EXPLAIN` chỉ-đọc cho query `SELECT` đã ghi. |
| `spring.api-studio.sql-profiler.explain.analyze` | `false` | Chạy `EXPLAIN ANALYZE` trong transaction `readOnly` tự rollback khi DB hỗ trợ. |
| `spring.api-studio.sql-profiler.explain.timeout-seconds` | `5` | Timeout (giây) cho truy vấn `EXPLAIN` (tối thiểu `1`). |
| `spring.api-studio.scenarios` | `[]` | Danh sách bài Lab tương tác khai báo bằng YAML (hỗ trợ `assertions` và `capture-vars`). |

---

## Kiến trúc, Kiểm thử & Tác giả

Xem **[ADR-0001: Architecture Decisions](./docs/adr/0001-architecture-decisions.md)** để hiểu chi tiết lý do chọn pure-JDK proxy, UI zero-build strict-CSP, production guardrails, single-pass SQL lexer và benchmark overhead.

```bash
# Chạy toàn bộ unit, MockMvc và Failsafe *IT (gồm Testcontainers PostgreSQL khi có Docker)
mvn -B clean verify

# Tạo lại demo.gif, screenshots & banner (tự tìm demo JAR mới nhất và chọn cổng trống)
python3 scripts/record-demo.py
```

Xây dựng bởi **Nguyễn Hoàng Dinh** ([@nhdinhdev03](https://github.com/nhdinhdev03)) theo giấy phép [MIT License](./LICENSE).
Nếu dự án giúp ích cho bạn, hãy tặng **1 ⭐** trên GitHub!
