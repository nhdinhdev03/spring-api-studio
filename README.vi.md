<div align="center">

<img src="./docs/assets/social-preview.png" alt="Spring API Studio Banner" width="100%" />

# ⚡ Spring API Studio

**Spring Boot 3 Starter cắm-là-chạy: biến `/api-studio` thành giao diện API Console chuẩn IDE tích hợp Auto-JWT Inspector & SQL / N+1 Query Profiler thời gian thực — không phụ thuộc thư viện UI hay proxy bên ngoài.**

[![CI](https://github.com/nhdinhdev03/spring-api-studio/actions/workflows/ci.yml/badge.svg)](https://github.com/nhdinhdev03/spring-api-studio/actions/workflows/ci.yml)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-orange?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot 3.4](https://img.shields.io/badge/Spring%20Boot-3.4.5-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![License: MIT](https://img.shields.io/badge/License-MIT-10B981.svg)](./LICENSE)

**[English](./README.md)** · **[Tiếng Việt](./README.vi.md)** · **[Bài viết Dev.to / Daily.dev](./docs/devto-article.md)** · **[Đóng góp](./CONTRIBUTING.md)**

</div>

---

## Demo trực tiếp

> Swagger UI chỉ cho bạn biết API trả về JSON gì. **Spring API Studio chỉ thẳng ra rằng API đó vừa bắn tới 7 câu query SQL.**

![Spring API Studio Demo](./docs/assets/demo.gif)

---

## Điểm nổi bật so với Swagger UI & Postman

| Tính năng | Spring API Studio | Swagger UI | Postman |
| :--- | :---: | :---: | :---: |
| Nhúng sẵn ngay trong Spring Boot (`/api-studio`) | ✅ | ✅ | ❌ |
| Chạy được kể cả khi không cài `springdoc-openapi` | ✅ | ❌ | ❌ |
| Tự bắt JWT từ response login & tự gắn Bearer header | ✅ | ❌ | ⚠️ (phải viết script) |
| Giải mã JWT Header/Payload & đếm ngược `exp` trực tiếp | ✅ | ❌ | ❌ |
| Theo dõi SQL waterfall & độ trễ từng request | ✅ | ❌ | ❌ |
| Tự động phát hiện lỗi **N+1 Query** kèm gợi ý sửa JPA | ✅ | ❌ | ❌ |
| Sinh snippet `cURL`, `HTTPie`, `Fetch`, `Axios` đồng bộ | ✅ | ⚠️ (chỉ cURL) | ✅ |
| Command Palette `Cmd/Ctrl+K` & chế độ Sáng/Tối | ✅ | ❌ | ✅ |
| Không cần CDN, Node build hay thư viện proxy ngoài | ✅ | ⚠️ | ❌ |

---

## Bắt đầu nhanh trong 60 giây

### Cách 1 — Chạy ngay ứng dụng Demo H2 (không cần cài DB)

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio
mvn -pl spring-api-studio-demo spring-boot:run
```

Mở **[http://localhost:8080/api-studio](http://localhost:8080/api-studio)** và thử 3 bước:
1. Chọn `POST /api/auth/login` → bấm **Send** (`alex@springstudio.dev` / `studio123`). JWT HS256 thật được tự động bắt và gắn vào các request sau.
2. Chọn `GET /api/orders/n-plus-one` → bấm **Send** → nhấn vào badge **`⚠ 7 SQL · N+1 DETECTED`** để xem 6 câu `SELECT` lặp trên bảng `order_items`.
3. Chọn `GET /api/orders/optimized` → bấm **Send** → thấy giảm xuống chỉ còn **`✓ 1 SQL`** nhờ `JOIN FETCH`.

### Cách 2 — Cắm vào dự án Spring Boot 3 có sẵn

Cài vào local Maven repository (trong lúc chờ phát hành Maven Central):

```bash
mvn -DskipTests install
```

Thêm 1 dependency duy nhất:

```xml
<dependency>
    <groupId>io.github.nhdinhdev03</groupId>
    <artifactId>spring-api-studio-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

> **Nếu dự án dùng Spring Security:** nhớ mở quyền truy cập `/api-studio/**` ở môi trường dev/local:
> ```java
> .requestMatchers("/api-studio", "/api-studio/**").permitAll()
> ```

---

## Ảnh chụp màn hình

| Cảnh báo N+1 & SQL Waterfall | Tối ưu `JOIN FETCH` (1 SQL) |
| :---: | :---: |
| ![N+1 Profiler](./docs/assets/screenshot-nplusone.png) | ![Optimized Query](./docs/assets/screenshot-optimized.png) |

| API Console & Auto-JWT | JWT Inspector & Đếm ngược `exp` |
| :---: | :---: |
| ![API Console](./docs/assets/screenshot-console.png) | ![JWT Inspector](./docs/assets/screenshot-jwt.png) |

---

## Kiến trúc hoạt động

```mermaid
flowchart LR
    UI["Embedded Studio UI (/api-studio)"] -->|"X-Api-Studio-Trace + Bearer JWT"| Filter["StudioTraceFilter"]
    Filter --> MVC["Spring MVC Controller / JPA"]
    MVC --> Proxy["Pure-JDK DataSource Proxy"]
    Proxy --> DB[("JDBC DB (H2 / PostgreSQL / MySQL / SQL Server)")]
    Proxy --> Ctx["ThreadLocal TraceContext"]
    Ctx --> Analyzer["SqlNormalizer + NPlusOneAnalyzer"]
    Analyzer --> Store["Bounded StudioTraceStore"]
    Filter -->|"X-Api-Studio-Sql-Count & NPlusOne headers"| UI
    Store -->|"/api-studio/internal/traces/{id}"| UI
```

---

## Cấu hình `application.yml`

| Thuộc tính | Mặc định | Mô tả |
| :--- | :--- | :--- |
| `spring.api-studio.enabled` | `true` | Bật/tắt toàn bộ Studio UI, API nội bộ và filter tracing. |
| `spring.api-studio.path` | `/api-studio` | Đường dẫn gắn giao diện Studio và `/internal/*`. |
| `spring.api-studio.title` | `Spring API Studio` | Tiêu đề hiển thị trên topbar và tab trình duyệt. |
| `spring.api-studio.open-api-path` | `/v3/api-docs` | Đường dẫn OpenAPI JSON tùy chọn để làm giàu mô tả & ví dụ. |
| `spring.api-studio.trace-all-requests` | `false` | Bật trace SQL cho mọi request kể cả khi không gửi header. |
| `spring.api-studio.sql-profiler.enabled` | `true` | Bọc `DataSource` để đo thời gian và thu thập SQL. |
| `spring.api-studio.sql-profiler.n-plus-one-threshold` | `3` | Số câu `SELECT` lặp lại tối thiểu để cảnh báo N+1 (min `2`). |
| `spring.api-studio.sql-profiler.slow-query-ms` | `100` | Ngưỡng đánh dấu query chậm (ms). |
| `spring.api-studio.sql-profiler.max-traces` | `200` | Số lượng trace gần nhất lưu trong bộ nhớ ring buffer. |

---

## Kiểm thử

```bash
mvn -B clean verify
```

---

## Tác giả & Giấy phép

Xây dựng bởi **Nguyễn Hoàng Dinh** ([@nhdinhdev03](https://github.com/nhdinhdev03)) theo giấy phép [MIT License](./LICENSE).
Nếu dự án hữu ích cho bạn, hãy tặng **1 ⭐** trên GitHub nhé!
