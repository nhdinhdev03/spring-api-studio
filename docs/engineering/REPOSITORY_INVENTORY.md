# Repository Inventory — Spring API Studio (`v0.3.0`)

**Baseline commit:** `64aaa2f` (`main`, clean working tree)  
**Environment:** Windows 11, OpenJDK `17.0.12`, Apache Maven `3.10.3`, Node `v22.18.0`, Docker CLI `28.3.2` (daemon unavailable locally), Python/Playwright unavailable locally.

## Module & Directory Structure

| Path | Type | Purpose |
| :--- | :--- | :--- |
| `pom.xml` | Maven parent (`pom`) | Spring Boot `3.4.5` parent, Java `17` target (`--release 17`), Enforcer, JaCoCo `0.8.12`, Surefire, Failsafe, `-Prelease` profile |
| `spring-api-studio-autoconfigure` | Maven JAR | Auto-configuration, properties, endpoint introspector, pure-JDK DataSource proxy, SQL normalizer/profiler, EXPLAIN service, embedded UI & internal controller |
| `spring-api-studio-starter` | Maven JAR | Container-agnostic starter aggregator (`spring-api-studio-autoconfigure`, `spring-boot-starter`, `spring-webmvc`, `jackson-databind`) + `SpringApiStudioStarter` marker class for Javadoc |
| `spring-api-studio-test` | Maven JAR | JUnit 5 SQL regression extension (`SqlProfilerExtension`), `SqlProfilerSession`, `SqlTraceAssert`, `StudioMockMvcResultMatchers`, `ContextCustomizerFactory` |
| `spring-api-studio-demo` | Maven JAR (app) | Example Spring Boot app (H2 + PostgreSQL profile, JWT HS256 demo auth, Spring Security, SpringDoc OpenAPI, 7 guided labs) |
| `playground/` | Static overlay | `playground-runtime.js` (2,599 lines) & `playground.css` (95 lines) powering the GitHub Pages sandbox |
| `scripts/` | Tooling | `build-playground.mjs` (192 lines), `verify-e2e.py` (496 lines), `record-demo.py` (443 lines) |
| `.github/` | CI/CD & governance | `workflows/{ci,pages,release}.yml`, `dependabot.yml`, PR & issue templates |
| `docs/` | Documentation | `adr/0001-architecture-decisions.md`, `devto-article.md`, screenshots & social preview PNG |
| `config/quality/` | Quality config (new) | `import-rules.xml` (Checkstyle-compatible ruleset matching repo import convention) |

## Source Metrics

| Category | Count | Notable Files |
| :--- | ---: | :--- |
| Java files (main + test) | 93 | `SqlNormalizer.java` (1,027 LOC), `ApiStudioProperties.java` (781 LOC), `StudioDataSourceProxyPostProcessor.java` (779 LOC), `StudioEndpointIntrospector.java` (770 LOC), `StudioTraceContext.java` (733 LOC), `StudioController.java` (623 LOC), `SqlExplainService.java` (471 LOC after fix) |
| Java imports | 1,019 → 1,031 | 0 duplicates, 0 wildcards, 1 unused removed, 13 unnecessary FQNs replaced with imports |
| Embedded UI assets | 4 | `index.html` (520 LOC), `app.css` (2,684 LOC), `app.js` (2,871 LOC), `favicon.svg` |
| Spring registrations | 3 | `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, `spring-api-studio-starter/META-INF/spring.provides`, `spring-api-studio-test/META-INF/spring.factories` |
| Config metadata | 2 | Auto-generated `META-INF/spring-configuration-metadata.json` (26 properties) + hand-maintained `META-INF/additional-spring-configuration-metadata.json` (25 duplicate properties + 2 value hints) |
| Test suites | 87 total | 70 in `autoconfigure` (+ `1` `PostgresProfilerIT`), 10 in `test`, 6 in `demo` |
| `TODO`/`FIXME`/`HACK`/`XXX` markers | 0 | Clean |
| Package-path mismatches | 0 | Clean |
