<div align="center">

<img src="./docs/assets/social-preview.png" alt="Spring API Studio v0.2.0 Banner" width="100%" />

# ⚡ Spring API Studio

**Spring Boot 3 Starter cắm-là-chạy: biến `/api-studio` thành giao diện API Console chuẩn IDE tích hợp Guided Labs thực hành, Multi-Role JWT Switcher, bắt tham số SQL thực tế & so sánh N+1 Query — không phụ thuộc thư viện UI hay proxy bên ngoài.**

[![Version](https://img.shields.io/badge/Version-0.2.0-10B981.svg)](./CHANGELOG.md)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-orange?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot 3.4](https://img.shields.io/badge/Spring%20Boot-3.4.5-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![License: MIT](https://img.shields.io/badge/License-MIT-10B981.svg)](./LICENSE)

**[English](./README.md)** · **[Tiếng Việt](./README.vi.md)** · **[Bộ bài viết Dev.to / Daily.dev](./docs/devto-article.md)** · **[Changelog](./CHANGELOG.md)**

</div>

---

## Demo trực tiếp (`v0.2.0`)

> Swagger UI chỉ cho bạn biết API trả về JSON gì. **Spring API Studio chỉ thẳng ra 7 câu query SQL, hiện rõ từng tham số truyền vào và so sánh trực tiếp trước/sau tối ưu.**

![Spring API Studio v0.2.0 Demo](./docs/assets/demo.gif)

---

## 6 bài Lab thực hành có sẵn trong giao diện (`Labs` tab)

Chạy ứng dụng demo bằng **1 lệnh Maven** hoặc **Docker**:

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio
mvn -pl spring-api-studio-demo spring-boot:run
```

*(Hoặc Docker: `docker build -t spring-api-studio-demo . && docker run --rm -p 8080:8080 spring-api-studio-demo`)*

Mở **[http://localhost:8080/api-studio](http://localhost:8080/api-studio)** → mở tab **`Labs`** bên trái để thực hành trực tiếp:

| Bài Lab | Kỹ năng thực hành thực tế | Kết quả nhìn thấy ngay |
| :--- | :--- | :--- |
| **N+1 vs Batched vs JOIN FETCH** | So sánh Lazy Loading, truy vấn `IN (...)` và `JOIN FETCH` | `7 SQL (⚠ N+1)` → `2 SQL` → `1 SQL` (`-85.7%`) |
| **RBAC & JWT Revocation Flow** | Chuyển đổi token `USER` ↔ `ADMIN`, đăng xuất thu hồi `jti` | `403` → `200` → `401` |
| **Slow SQL Detection** | Bắt query JDBC chậm thật (`>100ms`) | Badge `⚠ SLOW` + bound param `135` |
| **Validation & RFC 7807 Errors** | Bean Validation (`400`) & lỗi không tìm thấy (`404`) | JSON chuẩn `ProblemDetail` |
| **Pagination, Filter & Sort** | Tham số phân trang, lọc, tìm kiếm, sắp xếp | `PageResponse` thực tế |
| **Order CRUD & Status Machine** | `POST` (`INSERT`), `PATCH` (`UPDATE`), chặn chuyển trạng thái sai (`409`) | Thấy đủ SQL ghi trong waterfall |

**Tài khoản mẫu** (mã hóa BCrypt thật):
- **USER:** `alex@springstudio.dev` / `studio123`
- **ADMIN:** `admin@springstudio.dev` / `admin123`

---

## Điểm mới nổi bật ở `v0.2.0`

- **Bound SQL Parameter Capture & Masking**: Nhấn vào bất kỳ dòng SQL nào để mở rộng SQL đầy đủ, xem giá trị `$1`, `$2`... hoặc bật/tắt **`Inline Params`** (tự che `***REDACTED***` với `password`, `token`, `secret`...).
- **Side-by-Side Trace Compare**: Chọn `Baseline` và `Candidate` để xem ngay phần trăm giảm SQL, độ trễ và badge `N+1 RESOLVED`.
- **Multi-Role JWT Switcher**: Lưu nhiều phiên đăng nhập (`USER`, `ADMIN`) và chuyển đổi qua lại chỉ bằng 1 click ngay trên thanh topbar hoặc tab `JWT Inspector`.
- **Request History & Variables (`{{var}}`)**: Lưu lịch sử request trong trình duyệt (`localStorage`) và dùng biến `{{baseUrl}}`, `{{token}}` trong URL/header/body.
- **Assertions trực tiếp**: Kiểm tra nhanh `2xx OK`, `< 200ms`, `No N+1`, `SQL ≤ 3`.
- **Cảnh báo Production tự động**: Hiện banner cảnh báo nếu profile `prod`/`production` đang bật.

---

## Tích hợp vào dự án Spring Boot 3 có sẵn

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

> **Lưu ý Spring Security:** thêm `.requestMatchers("/api-studio", "/api-studio/**").permitAll()` trong profile dev/local, và tắt ở production bằng `spring.api-studio.enabled: false`.

---

## Ảnh chụp màn hình

| Cảnh báo N+1 & Tham số SQL thực tế | So sánh Trước / Sau (`-85.7% SQL`) |
| :---: | :---: |
| ![N+1 Profiler](./docs/assets/screenshot-nplusone.png) | ![Trace Compare](./docs/assets/screenshot-compare.png) |

| Guided Practice Labs & Assertions | Multi-Role JWT Switcher (`USER ↔ ADMIN`) |
| :---: | :---: |
| ![Guided Labs](./docs/assets/screenshot-console.png) | ![JWT Switcher](./docs/assets/screenshot-jwt.png) |

---

## Kiểm thử & Tác giả

```bash
mvn -B clean verify
```

Xây dựng bởi **Nguyễn Hoàng Dinh** ([@nhdinhdev03](https://github.com/nhdinhdev03)) theo giấy phép [MIT License](./LICENSE).
Nếu dự án giúp ích cho bạn, hãy tặng **1 ⭐** trên GitHub!
