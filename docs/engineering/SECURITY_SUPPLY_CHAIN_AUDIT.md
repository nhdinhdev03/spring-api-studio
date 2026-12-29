# Security & Supply Chain Audit — Spring API Studio (`v0.3.0`)

## Production Security Boundaries

| Control | Location | Status | Notes |
| :--- | :--- | :--- | :--- |
| Production profile guard | `OnApiStudioEnabledCondition.java`, `StudioController.java` | PASS | Fail-closed on `prod`/`production`/`prd` (tokenized on `[-_.]`) unless `allow-in-production=true`; mirrored HTTP `403` in controller |
| Auth failure header suppression | `StudioTraceFilter.java` | PASS | Omits `Duration-Ms`, `Sql-Count`, `Sql-Time-Ms`, `NPlusOne` on `401`/`403` by default |
| SQL parameter masking | `StudioTraceContext.java` | PASS | Enabled by default (`mask-sensitive-parameters=true`), 160-char pre-escape cap |
| EXPLAIN restrictions | `SqlExplainService.java` | **HARDENED** | Disabled by default; rejects non-`SELECT`, multi-statement `;`, unbound `?`, `***REDACTED***`; **added writable-CTE / data-modifying subquery guard** (`INSERT`/`UPDATE`/`DELETE`/`MERGE`/`CREATE`/`ALTER`/`DROP`/`TRUNCATE` after `(` in `WITH` queries); sets `readOnly=true`, enforces timeout, rolls back `analyze=true` |
| CSP & security headers | `StudioController.java`, `scripts/build-playground.mjs` | PASS | `default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; base-uri 'self'; object-src 'none'`, plus `nosniff`, `DENY`, `no-referrer`, `no-store` |
| Demo JWT handling | `DemoJwtService.java` | PASS | `SecureRandom` 256-bit fallback secret, constant-time `MessageDigest.isEqual`, enforces `alg=HS256`, `typ=JWT`, `iss`, and numeric unexpired `exp` |
| Session storage | `app.js` | PASS | Tokens stored in tab-scoped `sessionStorage` rather than `localStorage` |
| Trace retention | `StudioTraceStore.java` | PASS | Bounded ring buffer (`max-traces=200`, `max-queries-per-request=500`) |

## Supply Chain & CI/CD Review

| Area | Status | Evidence |
| :--- | :--- | :--- |
| Maven Enforcer | **HARDENED** | Added `DependencyConvergence` and `BanDuplicatePomDependencyVersions` (both PASSED on all 5 modules) |
| Dependency surface | **REDUCED** | Removed `spring-jdbc`, `spring-boot-starter-jdbc` (moved to `test`), and `spring-boot-configuration-processor` from `autoconfigure` compile/optional classpath; removed `spring-boot-test` and `assertj-core` from `test` optional classpath |
| Reproducible builds | PASS | `project.build.outputTimestamp` set in root `pom.xml` (`2026-12-28T00:00:00Z`) |
| GitHub Actions permissions | PASS | `ci.yml`: `contents: read`; `pages.yml`: `contents: read`, `pages: write`, `id-token: write`; `release.yml`: `contents: write` |
| Dependabot guardrails | PASS | `open-pull-requests-limit: 5`, grouped minor/patch, ignores Spring Boot `>= 4.0.0`, SpringDoc `>= 3.0.0`, Temurin `>= 22.0.0`, and `maven` JDK-suffix tags |
| Docker runtime image | PASS | Multi-stage layered JAR, non-root `UID 10001:10001`, `HEALTHCHECK` on `/api-studio/internal/info` |
| Secrets scan | PASS | No hardcoded API keys, tokens, or production credentials found in source |

## Deferred Tooling Recommendations

- **OWASP Dependency-Check / Trivy / CycloneDX:** Not added to the default Maven lifecycle to avoid slow NVD API downloads and flaky local builds. If desired, add `cyclonedx-maven-plugin` or a scheduled GitHub Actions Trivy scan as a separate non-blocking CI workflow.
- **GitHub Actions pinning:** Workflows currently use floating major tags (`@v7`, `@v6`, `@v5`, `@v4`); pinning to commit SHAs can be done if stricter supply-chain policy is required.
