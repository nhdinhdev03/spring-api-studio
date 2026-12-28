# Báo cáo Kiểm toán & Khắc phục CI/CD — Spring API Studio (`v0.3.0`)

**Ngày kiểm toán:** 2026-12-28  
**Repository:** `nhdinhdev03/spring-api-studio` (nhánh `main`, public)  
**Nguyên tắc thực hiện:** Giữ nguyên kiến trúc multi-module, **không xóa / skip test**, **không vô hiệu hóa workflow**, sửa lỗi tận gốc và xác minh bằng thực thi thật trên cả OpenJDK 17, OpenJDK 21, Testcontainers PostgreSQL 16, `-Prelease`, Docker Buildx và Playwright E2E.

---

## 1. Tóm tắt điều hành (Executive Summary)

Qua điều tra toàn bộ GitHub Actions API, check-run annotations, workflows, `Dockerfile`, `pom.xml`, dependencies và chạy thực nghiệm lại toàn bộ pipeline trên môi trường sạch:

1. **Nguyên nhân trực tiếp khiến toàn bộ `build-and-test` thất bại trên GitHub (bao gồm ảnh chụp đính kèm):** **KHÔNG phải do lỗi mã nguồn, Java, Maven hay test.** Tất cả các lần chạy đều bị GitHub từ chối ngay ở hàng đợi cấp phát runner (`runner_id = 0`, `steps = 0`) với thông báo nguyên văn:
   > `"The job was not started because your account is locked due to a billing issue."`
2. **Nguyên nhân `docker-smoke` bị `skipped`:** Do ràng buộc `needs: build-and-test` trong `.github/workflows/ci.yml`. Khi upstream matrix `build-and-test (17/21)` thất bại, GitHub Actions tự động cascade trạng thái `skipped` xuống job phụ thuộc. Đây là hành vi quality gate đúng chuẩn và **phải giữ nguyên**.
3. **5 lỗi tiềm ẩn / lỗi chặn phát hành thật sự đã được phát hiện và sửa tận gốc** trong quá trình kiểm toán sâu:
   - **Critical Release Blocker (`release.yml`):** `maven-javadoc-plugin:3.10.1` trong profile `-Prelease` **sẽ đánh sập quy trình phát hành Maven Central ngay từ tag `v0.3.0`** trên `spring-api-studio-starter` với lỗi `No public or protected classes found to document`.
   - **Critical Docker CI Bug (`ci.yml`):** `docker-smoke` dùng `docker/setup-buildx-action@v3` nhưng gọi `docker build` thiếu `--load` → image có thể không nạp về host Docker daemon khiến `docker run` lỗi `Unable to find image locally`, đồng thời thiếu kiểm tra HTTP payload từ host.
   - **Release Hygiene (`pom.xml` & `release.yml`):** `maven-gpg-plugin` dùng tham số deprecated `passphraseServerId` và `help:evaluate` thiếu cờ `-N`.
   - **Docker Context Bloat (`.dockerignore`):** Thiếu loại trừ `playground`, `_site`, `CI_CD_REMEDIATION_REPORT.md` (sau khi thêm, build context chỉ còn **`20.80 kB`**).
   - **Dependabot Guardrails (`.github/dependabot.yml`):** Không có `open-pull-requests-limit`, grouping hay rule chặn major breaking upgrade (dẫn tới 11 PR mở tràn lan, bao gồm Spring Boot `4.2.1` và Maven/Temurin JDK `25`/`27`).
4. **Kết quả xác minh thực tế 100% PASS** trên toàn bộ ma trận sau khi sửa:
   - **OpenJDK 17.0.21.1** (`mvn -B clean verify`): **87/87 PASS** (`0` fail, `0` error, `0` skip, gồm `PostgresProfilerIT` trên PostgreSQL 16).
   - **OpenJDK 21.0.13** (`mvn -B clean verify`): **87/87 PASS** (`0` fail, `0` error, `0` skip, gồm `PostgresProfilerIT`).
   - **`-Prelease` dry-run** (`mvn -B -Prelease clean verify -Dgpg.skip=true`): **5/5 reactor modules SUCCESS**, tạo đủ 8 file `-javadoc.jar` & `-sources.jar`, **0 cảnh báo `passphraseServerId`**.
   - **Docker Buildx `--load` smoke test**: `DOCKER_SMOKE_EXIT=0`, `IMAGE_UID=10001`, `healthy` (5/30), host `curl /api-studio/internal/info` xác nhận `"sqlProfilerEnabled":true`.
   - **Playwright E2E (Real Spring Boot & Static Playground)**: **PASS 100%** (17 routes, 7/7 labs = 25/25 steps, 0 console/page errors).

---

## 2. Phân tích pháp y nguyên nhân `build-and-test` thất bại (Forensic Analysis)

Kiểm tra trực tiếp qua `gh api repos/nhdinhdev03/spring-api-studio/actions/runs/{id}/jobs` và `/check-runs/{job_id}/annotations`:

| Run ID | Workflow | Commit SHA | Job | Kết luận | `runner_id` | `steps` | Thời gian | Annotation chính xác từ GitHub |
| :--- | :--- | :--- | :--- | :--- | :---: | :---: | :---: | :--- |
| `52210197985` | `CI` | `9d903a0` (v0.1.0) | `build-and-test (21)` (`161452078420`) | `failure` | `0` | `0` | 5s | `The job was not started because your account is locked due to a billing issue.` |
| `52210197985` | `CI` | `9d903a0` (v0.1.0) | `build-and-test (17)` (`161452078809`) | `failure` | `0` | `0` | 10s | `The job was not started because your account is locked due to a billing issue.` |
| `52229701882` | `CI` | `4cff095` (v0.2.0) | `build-and-test (21)` (`161514476446`) | `failure` | `0` | `0` | 7s | `The job was not started because your account is locked due to a billing issue.` |
| `52229701882` | `CI` | `4cff095` (v0.2.0) | `build-and-test (17)` (`161514476690`) | `failure` | `0` | `0` | 7s | `The job was not started because your account is locked due to a billing issue.` |
| **`52261989050`** *(ảnh chụp)* | `CI` | `2f76b53` (v0.3.0) | `build-and-test (21)` (`161617892498`) | `failure` | `0` | `0` | **5s** | `The job was not started because your account is locked due to a billing issue.` |
| **`52261989050`** *(ảnh chụp)* | `CI` | `2f76b53` (v0.3.0) | `build-and-test (17)` (`161617892983`) | `failure` | `0` | `0` | **21s** | `The job was not started because your account is locked due to a billing issue.` |
| **`52261989050`** *(ảnh chụp)* | `CI` | `2f76b53` (v0.3.0) | `docker-smoke` (`161618076479`) | `skipped` | `null` | `0` | 0s | *(Cascaded skip do `needs: build-and-test`)* |
| `52272621492` | `CI` | `03ebc3e` | `playground-verify` (`161653091550`) | `failure` | `0` | `0` | 7s | `The job was not started because your account is locked due to a billing issue.` |
| `52272621492` | `CI` | `03ebc3e` | `build-and-test (17)` (`161653091804`) | `failure` | `0` | `0` | 7s | `The job was not started because your account is locked due to a billing issue.` |
| `52272621492` | `CI` | `03ebc3e` | `build-and-test (21)` (`161653091986`) | `failure` | `0` | `0` | 6s | `The job was not started because your account is locked due to a billing issue.` |
| `52272621492` | `CI` | `03ebc3e` | `docker-smoke` (`161653152159`) | `skipped` | `null` | `0` | 0s | *(Cascaded skip do `needs: build-and-test`)* |
| `52272621237` | `Deploy Interactive Playground` | `03ebc3e` | `build` (`161653091085`) | `failure` | `0` | `0` | 6s | `The job was not started because your account is locked due to a billing issue.` |
| `52272621237` | `Deploy Interactive Playground` | `03ebc3e` | `deploy` (`161653145445`) | `skipped` | `null` | `0` | 0s | *(Cascaded skip do `needs: build`)* |

**Vì sao một số dynamic workflow vẫn `success`?**
- `Dependabot Updates` (`event: dynamic`, ví dụ `52272838299`) và `pages-build-deployment` (`event: dynamic`, nhánh `gh-pages`, run `52273489942`) chạy trên hạ tầng nội bộ miễn phí của GitHub, **không** dùng billing quota của Actions runner thông thường.
- Ngược lại, **tất cả** custom workflow (`CI`, `Deploy Interactive Playground`, và 11 PR Dependabot kích hoạt `CI`) đều bị chặn ở bước cấp phát `ubuntu-latest` runner. Do đó `gh run view --log-failed` trả `log not found` (job chưa từng khởi động bất kỳ step nào).

---

## 3. Vì sao `docker-smoke` bị `skipped`?

Trong `.github/workflows/ci.yml`:

```yaml
docker-smoke:
  runs-on: ubuntu-latest
  timeout-minutes: 15
  needs: build-and-test
```

- Khi bất kỳ matrix leg nào của `build-and-test` (`java-version: ['17', '21']`) có trạng thái khác `success`, GitHub Actions tự động đánh dấu `docker-smoke` là `skipped`.
- **Không nên xóa `needs: build-and-test`**, vì chỉ nên tốn thời gian build & smoke Docker image sau khi unit tests, `@DataJpaTest`, MockMvc và Testcontainers PostgreSQL IT đã vượt qua trên cả JDK 17 lẫn JDK 21.

---

## 4. Kiểm toán toàn bộ Workflows, Build Configs & Các bản vá tận gốc

### 4.1 Bảng kiểm toán cấu hình

| Tệp | Vai trò | Đánh giá / Phát hiện | Trạng thái |
| :--- | :--- | :--- | :--- |
| `.github/workflows/ci.yml` | Matrix JDK 17/21 + `docker-smoke` + `playground-verify` | Quyền `contents: read`, `concurrency`, `timeout-minutes` chuẩn. **Phát hiện lỗi tiềm ẩn:** sau `docker/setup-buildx-action@v3` gọi `docker build` không có `--load`; thiếu kiểm tra HTTP payload từ host. | **Đã sửa** |
| `.github/workflows/release.yml` | Tag-triggered Maven Central Portal + GitHub Release | Thiếu cờ `-N` ở `mvn help:evaluate`. **Phát hiện lỗi chặn phát hành:** gọi `-Prelease` sẽ fail trên `spring-api-studio-starter` javadoc. | **Đã sửa** |
| `.github/workflows/pages.yml` | Build & deploy zero-drift Interactive Playground | Quyền tối thiểu `contents: read`, `pages: write`, `id-token: write`, `path: _site`, Node 22 chuẩn xác. YAML hợp lệ. | **Ổn định (giữ nguyên)** |
| `.github/dependabot.yml` | Cập nhật tự động Maven / Actions / Docker | Thiếu `open-pull-requests-limit`, `groups` và `ignore` major breaking jumps → sinh 11 PR mở tràn lan. | **Đã sửa** |
| `Dockerfile` | Multi-stage layered JAR (`maven:3.9-eclipse-temurin-21` → `eclipse-temurin:21-jre-noble`) | Có cache mount `/root/.m2`, non-root `UID 10001`, `HEALTHCHECK` `/api-studio/internal/info`, JVM memory flags hợp lý. | **Ổn định** |
| `.dockerignore` | Lọc build context cho Docker | Chưa loại trừ `playground`, `_site`, `CI_CD_REMEDIATION_REPORT.md`. | **Đã sửa** |
| `pom.xml` (root & 4 modules) | Enforcer, Compiler (`-parameters`), JaCoCo, Surefire/Failsafe, `-Prelease` | Enforcer `[3.9,)` Maven / `[17,)` Java chuẩn, `docker-java.properties` ghim `api.version=1.41` tương thích Docker 29+. **Phát hiện:** `passphraseServerId` deprecated trong `maven-gpg-plugin:3.2.7`. | **Đã sửa** |
| `spring-api-studio-starter` | Starter aggregator (`spring-webmvc`, không kéo Tomcat) | Chỉ có `package-info.java` → `maven-javadoc-plugin:3.10.1` báo `error: No public or protected classes found to document.` | **Đã sửa tận gốc** |

### 4.2 Chi tiết 5 bản vá đã áp dụng

1. **Fix 1 — Critical Release Blocker ([SpringApiStudioStarter.java](file:///home/antigravity/nhdinhdev03/spring-api-studio/spring-api-studio-starter/src/main/java/io/github/nhdinhdev03/apistudio/starter/SpringApiStudioStarter.java)):**
   - Thêm utility marker class `public final class SpringApiStudioStarter` (constructor private, Javadoc đầy đủ) thay vì tắt/skip Javadoc, đảm bảo Maven Central Portal nhận được `spring-api-studio-starter-0.3.0-javadoc.jar` hợp lệ (`85K`).
2. **Fix 2 — Critical Docker CI Bug ([ci.yml](file:///home/antigravity/nhdinhdev03/spring-api-studio/.github/workflows/ci.yml)):**
   - Đổi `docker build --build-arg SKIP_TESTS=true -t spring-api-studio-demo:ci .` → `docker buildx build --load --build-arg SKIP_TESTS=true -t spring-api-studio-demo:ci .`.
   - Khi container chuyển sang `healthy`, bổ sung kiểm tra host-side: `curl -fsS http://127.0.0.1:8080/api-studio/internal/info | grep -q '"sqlProfilerEnabled":true'`.
3. **Fix 3 — Release Hygiene ([pom.xml](file:///home/antigravity/nhdinhdev03/spring-api-studio/pom.xml), [release.yml](file:///home/antigravity/nhdinhdev03/spring-api-studio/.github/workflows/release.yml)):**
   - Gỡ tham số deprecated `<passphraseServerId>gpg.passphrase</passphraseServerId>` khỏi `maven-gpg-plugin` (vì `release.yml` đã truyền `MAVEN_GPG_PASSPHRASE`).
   - Thêm `-N` (`--non-recursive`) vào `mvn -B -N -q -DforceStdout help:evaluate -Dexpression=project.version`.
4. **Fix 4 — Docker Build Context ([.dockerignore](file:///home/antigravity/nhdinhdev03/spring-api-studio/.dockerignore)):**
   - Loại trừ `playground`, `_site`, `CI_CD_REMEDIATION_REPORT.md` (giữ context ở mức `20.80 kB`).
5. **Fix 5 — Dependabot Guardrails ([dependabot.yml](file:///home/antigravity/nhdinhdev03/spring-api-studio/.github/dependabot.yml)):**
   - Đặt `open-pull-requests-limit: 5`, nhóm cập nhật minor/patch (`maven-minor-patch`, `actions-minor-patch`), và thêm `ignore` chặn major breaking jumps (`org.springframework.boot:* >= 4.0.0`, `org.springdoc:* >= 3.0.0`, `eclipse-temurin >= 22.0.0`, `maven >= 3.10.0`).

### 4.3 Đánh giá Maven Dependencies & 11 PR Dependabot đang mở

- `mvn -B dependency:analyze -DignoreNonCompile=true` không có lỗi compile/runtime nghiêm trọng; các cảnh báo chủ yếu đến từ mô hình starter/optional dependency có chủ đích của Spring Boot (`spring-boot-starter-test`, `spring-boot-starter-web`, `spring-boot-configuration-processor`, transitive Spring Framework jars).
- **Khuyến nghị triage 11 Dependabot PR đang mở (sau khi mở khóa billing):**
  - **Nên ĐÓNG (breaking major, phá vỡ hợp đồng Spring Boot 3 / Java 17–21 LTS):**
    - `#8` `spring-boot-starter-parent` `3.4.5 → 4.2.1`
    - `#7` `spring-boot-configuration-processor` `3.4.5 → 4.2.1`
    - `#3` `eclipse-temurin` `21-jre-noble → 25-jre-noble`
    - `#1` `maven` `3.9-eclipse-temurin-21 → 3.10.2-eclipse-temurin-27`
  - **Có thể review/merge dần sau khi CI xanh:**
    - `#11` `central-publishing-maven-plugin` `0.7.0 → 0.12.0`
    - `#10` `maven-gpg-plugin` `3.2.7 → 3.2.8`
    - `#9` `jacoco-maven-plugin` `0.8.12 → 0.8.16`
    - `#6` `actions/checkout` `4 → 7`, `#5` `actions/setup-java` `4 → 6`, `#4` `actions/upload-artifact` `4 → 7`, `#2` `docker/setup-buildx-action` `3 → 4` (chú ý kiểm tra release notes về yêu cầu Node runtime trên runner).

---

## 5. Kết quả kiểm thử thực tế 100% (Empirical Verification)

Tất cả các kiểm thử dưới đây đều được chạy **trực tiếp sau các bản vá cuối cùng** trên môi trường Ubuntu 24.04 + Docker Engine `29.10.0` (Buildx `v0.39.0`, API `1.57`):

| Hạng mục kiểm thử | Lệnh thực thi | Kết quả thực tế |
| :--- | :--- | :--- |
| **Release Profile Dry-Run** | `JAVA_HOME=...java-21... mvn -B -Prelease clean verify -Dgpg.skip=true` | **PASS** (`01:02 min`, 5/5 module `SUCCESS`, 87/87 tests, tạo đủ 8 file `-javadoc.jar` & `-sources.jar` gồm starter `85K`, **0 cảnh báo `passphraseServerId`**) |
| **POM Version Eval (`-N`)** | `mvn -B -N -q -DforceStdout help:evaluate -Dexpression=project.version` | **PASS** (`0.3.0`) |
| **CI Matrix Leg 1 — JDK 17** | `JAVA_HOME=...java-17... mvn -B clean verify` | **PASS** (`40.501s`, **87/87 tests**: `autoconfigure` 70 + `PostgresProfilerIT` 1 [`4.543s`], `test` 10, `demo` 6; `0` fail, `0` error, `0` skip) |
| **CI Matrix Leg 2 — JDK 21** | `JAVA_HOME=...java-21... mvn -B clean verify` | **PASS** (`39.488s`, **87/87 tests**: `autoconfigure` 70 + `PostgresProfilerIT` 1 [`4.218s`], `test` 10, `demo` 6; `0` fail, `0` error, `0` skip) |
| **Docker Buildx Smoke Test** | `docker buildx build --load --build-arg SKIP_TESTS=true -t spring-api-studio-demo:ci .` + UID + Healthcheck + `curl` | **PASS** (`DOCKER_SMOKE_EXIT=0`, context `20.80 kB`, `IMAGE_UID=10001`, `Healthcheck 5/30: healthy`, `"sqlProfilerEnabled":true`) |
| **Real Spring Boot E2E** | `python3 scripts/verify-e2e.py --mode spring-boot` | **PASS 100%** (17 routes, 7/7 labs = 25/25 steps, Compare `-85.7%`, Slow SQL `153.8 ms`, `DUP=1` + `EXPLAIN`, CRUD `BATCH 2` + `204`, 0 console/page errors) |
| **Static Playground E2E** | `node scripts/build-playground.mjs --out _site && python3 scripts/verify-e2e.py --mode playground --site-dir _site` | **PASS 100%** (`296.6 KB` core payload, 17 routes, 7/7 labs = 25/25 steps, Slow SQL `137.0 ms`, responsive 4 viewports, 0 console/page errors) |
| **YAML Syntax Validation** | Ruby Psych `YAML.load_file` trên cả 4 file | **PASS** (`ci.yml`, `release.yml`, `pages.yml`, `dependabot.yml` đều `YAML OK`) |

### Số liệu Benchmark (`ProfilerOverheadBenchmarkTest`) & JaCoCo Coverage

- **JDK 17 (`2,000` JDBC queries):** `direct=24.92 ms`, `proxied_untraced=14.54 ms` (`-5.19 µs/query`), `proxied_traced=197.61 ms` (`86.34 µs/query`), `SqlNormalizer` (`2,161` chars): **`6,815 ops/sec`**, `StudioTraceStore` (32 threads, `6,400` ops): **`34.94 ms`**.
- **JDK 21 (`2,000` JDBC queries):** `direct=14.14 ms`, `proxied_untraced=15.52 ms` (`0.69 µs/query`), `proxied_traced=167.39 ms` (`76.62 µs/query`), `SqlNormalizer` (`2,161` chars): **`7,916 ops/sec`**, `StudioTraceStore` (32 threads, `6,400` ops): **`24.05 ms`**.
- **JaCoCo Coverage (JDK 21):**
  - `spring-api-studio-autoconfigure` (`jacoco`): Lines **77.7%** (2502/3221), Branches **60.7%** (1592/2621), Instructions **80.5%**
  - `spring-api-studio-autoconfigure` (`jacoco-it` / `PostgresProfilerIT`): Lines **33.2%** (1070/3221), Branches **24.6%** (645/2621), Instructions **35.6%**
  - `spring-api-studio-test` (`jacoco`): Lines **89.5%** (519/580), Branches **69.5%** (235/338), Instructions **89.2%**
  - `spring-api-studio-demo` (`jacoco`): Lines **88.4%** (608/688), Branches **52.9%** (109/206), Instructions **91.5%**

*(Ghi chú: Testcontainers `1.20.x` kết nối Docker Engine `29.10.0` hoạt động trơn tru nhờ `docker-java.properties` đặt `api.version=1.41`. Hình ảnh `spring-api-studio-demo:ci` và container `studio-smoke` tạm đã được dọn dẹp sau khi test.)*

---

## 6. Runbook mở khóa GitHub Actions & Kích hoạt CI xanh (Thao tác phía chủ tài khoản)

Do lỗi còn lại duy nhất là khóa thanh toán cấp tài khoản GitHub (`account is locked due to a billing issue`), vui lòng thực hiện 3 bước sau:

1. **Mở khóa billing trên GitHub:** Truy cập **GitHub → Settings → Billing and plans → Payment information**, xử lý khoản phí/phương thức thanh toán hoặc mở khóa hạn mức Actions (với repo public, Actions runner là miễn phí nhưng tài khoản vẫn bị chặn nếu có billing lock).
2. **Chạy lại workflow `CI` trên nhánh `main`:**
   ```bash
   gh workflow run ci.yml --ref main
   gh workflow run pages.yml --ref main
   ```
   *(Hoặc bấm **Re-run all jobs** trên tab Actions của GitHub).*
3. **(Tùy chọn) Chuyển GitHub Pages về GitHub Actions:** Sau khi `pages.yml` chạy xanh, vào **Repo Settings → Pages → Source** đổi từ nhánh `gh-pages` về **GitHub Actions** để mọi lần push thay đổi UI lên `main` tự động deploy zero-drift. Hiện tại site live `https://nhdinhdev03.github.io/spring-api-studio/` vẫn đang hoạt động `HTTP 200` bình thường qua nhánh `gh-pages`.
4. **Dọn dẹp PR Dependabot cũ:** Đóng các PR major breaking (`#1`, `#3`, `#7`, `#8`) và rebase/đóng các PR trùng lặp sau khi `.github/dependabot.yml` mới có hiệu lực.

---

**Kết luận:** Mã nguồn, test suite (87/87 trên cả JDK 17 & JDK 21 + PostgreSQL 16 Testcontainers), cấu hình `-Prelease`, Docker Buildx image (`UID 10001`, `healthy`), Playwright E2E và cú pháp toàn bộ 4 file YAML đều đã được **khắc phục tận gốc và xác minh PASS 100% thực tế**. Pipeline GitHub Actions sẵn sàng chuyển sang **xanh toàn bộ** ngay khi tài khoản GitHub được mở khóa billing.
