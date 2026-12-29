# Regression Test Report — Spring API Studio (`v0.3.0`)

## Verification Matrix

| Level | Command / Check | Result | Evidence |
| :--- | :--- | :--- | :--- |
| L1–L2 | `mvn -B -ntp clean test -T 1C` | **PASS** | `86/86` tests (`70` `autoconfigure`, `10` `test`, `6` `demo`), `0` failures, `0` errors, `0` skipped; includes new writable-CTE `EXPLAIN` 400 test |
| L3 | `mvn -B -ntp clean verify` (baseline) | **PARTIAL (env)** | `autoconfigure` Surefire `70/70` PASS; Failsafe `PostgresProfilerIT` errored (`Could not find a valid Docker environment`) because Docker daemon is not running locally |
| L4 | `mvn -B -ntp dependency:tree`, `dependency:analyze`, `dependency:analyze-dep-mgt` | **PASS** | `0` dep-mgt mismatches; `autoconfigure` compile/optional `23/8 → 14/3`; `test` optional `4 → 2`; `0` non-test-scoped test-only warnings in `autoconfigure` |
| L5 | `maven-enforcer-plugin` | **PASS** | `RequireMavenVersion`, `RequireJavaVersion`, `DependencyConvergence`, and `BanDuplicatePomDependencyVersions` all passed across all 5 modules |
| L5b | `-Prelease` packaging (`mvn -B -ntp -Prelease package "-DskipTests" "-Dgpg.skip=true"`) | **PASS** | All 4 JAR modules produced main JAR + `-sources.jar` + `-javadoc.jar` cleanly (`32.7 s`) |
| L5c | Config metadata generation | **PASS** | `spring-api-studio-autoconfigure/target/classes/META-INF/spring-configuration-metadata.json` generated all **26 properties** after removing redundant processor compile dep |
| L5d | Static Java import & FQN scan | **PASS** | 93 files, 1,031 imports: `0` duplicates, `0` wildcards, `0` unused candidates, `0` unnecessary FQNs |
| L6 | Frontend syntax & playground build (`node --check` + `scripts/build-playground.mjs`) | **PASS** | Zero syntax errors, zero template drift, `323.8 KB` core payload, all hashed asset refs verified |
| L7 | Docker build smoke test | **UNAVAILABLE** | Docker CLI `28.3.2` installed, daemon not running locally |
| L8 | Playwright E2E (`scripts/verify-e2e.py`) | **UNAVAILABLE** | Python / Playwright not installed locally |
| L9 | JDK 21 matrix leg | **UNAVAILABLE** | Only OpenJDK `17.0.12` installed locally (compiled with `--release 17`; CI matrix covers JDK 17 + 21) |

## New Regression Test Added

- `StudioControllerWebMvcTest.enforcesExplainStatusCodesAcrossDisabledMissingBadSqlAndValidH2Select`: added case `#4` (`WITH d AS (DELETE FROM widgets WHERE id = 1 RETURNING id) SELECT id FROM d`) verifying HTTP `400 Bad Request`.
