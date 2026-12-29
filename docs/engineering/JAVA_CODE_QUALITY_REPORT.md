# Java Code Quality Report — Spring API Studio (`v0.3.0`)

## Scope & Approach

Inspected all 93 Java files with focus on the 12 core classes (`StudioDataSourceProxyPostProcessor`, `StudioTraceContext`, `StudioTraceContextHolder`, `StudioTraceStore`, `NPlusOneAnalyzer`, `SqlNormalizer`, `SqlOriginResolver`, `SqlExplainService`, `StudioController`, `StudioEndpointIntrospector`, `SqlProfilerExtension`, `SqlProfilerSession`). Per engineering discipline, stable implementations were **not** rewritten speculatively.

## Findings

| Severity | File | Finding | Disposition |
| :--- | :--- | :--- | :--- |
| **Medium (Defense-in-Depth)** | `SqlExplainService.java` | `SqlNormalizer.extractOperation()` skips CTE bodies, so a writable CTE (`WITH d AS (DELETE FROM t RETURNING *) SELECT * FROM d`) returned `"SELECT"` and bypassed the `SELECT`-only check before hitting JDBC `setReadOnly(true)`. | **Fixed** (+ regression test in `StudioControllerWebMvcTest`). Now rejects `INSERT`/`UPDATE`/`DELETE`/`MERGE`/`CREATE`/`ALTER`/`DROP`/`TRUNCATE` immediately after `(` in `WITH` queries. |
| Low | `StudioController.java:438` | Used synchronized `StringBuffer` for local template rendering in `renderIndex()`. | **Fixed** — switched to `StringBuilder` (Java 17 `Matcher.appendReplacement(StringBuilder, String)`). |
| Low | `StudioTraceFilterWebMvcTest.java`, `SqlExplainService.java`, `OrderController.java`, `ProductController.java`, `StudioDataSourceProxyTest.java`, `StudioControllerWebMvcTest.java`, `SqlProfilerDataJpaSliceTest.java` | 1 unused import + 14 unnecessary FQNs. | **Fixed** (see `IMPORT_OPTIMIZATION_REPORT.md`). |
| Info | `SqlExplainService.java:30` | Allocates a private `static final ObjectMapper` instead of accepting the Spring `ObjectMapper` bean. | Deferred — changing constructor would alter API surface for minimal gain (`EXPLAIN` JSON plans are small and rare). |
| Info | `StudioTraceStore.java:32-44` | Manual `while (records.size() > maxTraces)` eviction loop instead of `LinkedHashMap.removeEldestEntry`. | Deferred — current code is clear, thread-safe, and runs 6,400 concurrent ops in ~32 ms. |
| Info | `OnApiStudioEnabledCondition.java:26` | Duplicates `DEFAULT_BLOCKED_PROFILES = List.of("prod", "production", "prd")` from `ApiStudioProperties`. | Deferred — intentional decoupling avoids instantiating `ApiStudioProperties` inside condition evaluation. |
| Info | `StudioController.java:606` | Defines private `round2(double)` identical to package-private `NPlusOneAnalyzer.round2(double)`. | Deferred — cross-package visibility change not justified for a 1-line helper. |
| Info | `SqlOriginResolver.java:90` | `StackWalker.walk` iterates up to 200 frames without short-circuiting after 5 preferred frames. | Deferred — full scan up to 200 frames is needed to detect `org.hibernate.proxy.*` + serialization OSIV frames. |

## Quality Gates

- Enabled `DependencyConvergence` and `BanDuplicatePomDependencyVersions` in `maven-enforcer-plugin`.
- Added `config/quality/import-rules.xml` documenting the Checkstyle-compatible import rules.
- Spotless/PMD/Error Prone were **not** added to the default build to avoid overlapping plugin overhead on a small 93-file repo; they can be evaluated later as optional profiles if contributor volume grows.
