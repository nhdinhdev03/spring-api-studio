# Maven Dependency Audit — Spring API Studio (`v0.3.0`)

## Classification Summary

| Dependency | Module | Classification | Before → After |
| :--- | :--- | :--- | :--- |
| `spring-boot-autoconfigure` | `autoconfigure` | A. Essential Compile | `compile` (unchanged) |
| `org.slf4j:slf4j-api` | `autoconfigure` | A. Essential Compile | **Hidden transitive → explicit `compile`** |
| `spring-webmvc`, `jakarta.servlet-api`, `jackson-databind` | `autoconfigure` | E. Optional Integration | `compile (optional)` (unchanged) |
| `spring-boot-starter-jdbc` | `autoconfigure` | C. Essential Test | **`compile (optional)` → `test`** |
| `spring-jdbc` | `autoconfigure` | G. Redundant (test transitive) | **`compile (optional)` → removed** (provided by `spring-boot-starter-jdbc:test`) |
| `spring-boot-configuration-processor` | `autoconfigure` | D. Build Tooling | **`compile (optional)` → removed** (retained in `<annotationProcessorPaths>`) |
| `h2`, `postgresql`, `testcontainers/*`, `spring-boot-starter-test`, `spring-boot-starter-web` | `autoconfigure` | C. Essential Test | `test` (unchanged) |
| `spring-api-studio-autoconfigure`, `spring-boot-starter`, `spring-webmvc`, `jackson-databind` | `starter` | A. Essential Aggregator | `compile` (unchanged) |
| `spring-api-studio-autoconfigure`, `junit-jupiter-api`, `spring-test` | `test` | A. Essential Compile | `compile` (unchanged) |
| `spring-boot-test` | `test` | H. Unused — Verified (main) | **`compile (optional)` → removed** (already in `spring-boot-starter-test:test`) |
| `assertj-core` | `test` | H. Unused — Verified (main) | **`compile (optional)` → removed** (`SqlTraceAssert` has zero AssertJ dependency) |
| `spring-webmvc` | `test` | G. Overly broad optional | **`compile (optional)` → narrowed to `spring-web (optional)`** |
| `jakarta.servlet-api` | `test` | E. Optional Integration | `compile (optional)` (unchanged) |
| `spring-api-studio-starter`, `starter-web`, `starter-data-jpa`, `starter-security`, `starter-validation`, `springdoc-openapi-starter-webmvc-api`, `h2`, `postgresql` | `demo` | A/F. Demo App | Unchanged |

## Evidence from `mvn dependency:analyze`

### `spring-api-studio-autoconfigure`
- **Before:** `slf4j-api` reported *used undeclared*; `spring-boot-starter-jdbc` and `spring-boot-configuration-processor` reported *unused declared*; `HikariCP` and `spring-jdbc` reported *non-test scoped test only*.
- **After:** `0` non-test-scoped test-only warnings; `slf4j-api` no longer undeclared; `spring-boot-configuration-processor` no longer unused declared; `META-INF/spring-configuration-metadata.json` still generated all **26 properties**.

### `spring-api-studio-test`
- **Before:** `spring-boot-test` *unused declared*; `assertj-core` and `spring-webmvc` *non-test scoped test only*; `spring-web` *used undeclared*.
- **After:** `spring-boot-test`, `assertj-core`, and `spring-webmvc` cleared from `compile`/`optional`; `spring-web` explicitly declared `optional`.

## Enforcement & Remaining Notes

- Added `<dependencyConvergence/>` and `<banDuplicatePomDependencyVersions/>` to root `maven-enforcer-plugin` (**PASSED** on all 5 modules).
- `dependency:analyze-dep-mgt` reports **0 mismatches** across all 5 modules.
- Remaining `dependency:analyze` warnings are expected Spring Boot starter/bytecode artifacts (e.g., `starter` aggregator intentionally has no direct code calls to its dependencies; `autoconfigure` tests use `spring-boot-starter-test` umbrella). Do **not** blindly suppress or replace Boot starters with dozens of direct sub-artifact coordinates.
