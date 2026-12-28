# Contributing to Spring API Studio

Thank you for your interest in contributing to **Spring API Studio**!

## Development Setup

- **Java 17+** (tested on JDK 17 and JDK 21)
- **Maven 3.9+**
- **Docker** (optional — required for Testcontainers PostgreSQL `*IT` integration tests and container smoke checks)

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio

# Install modules locally and launch the zero-setup H2 demo app
mvn -DskipTests install && mvn -pl spring-api-studio-demo spring-boot:run
```

Then open [http://localhost:8080/api-studio](http://localhost:8080/api-studio).

To run the demo against PostgreSQL instead of H2:

```bash
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/spring_api_studio \
SPRING_DATASOURCE_USERNAME=postgres \
SPRING_DATASOURCE_PASSWORD=postgres \
mvn -pl spring-api-studio-demo spring-boot:run -Dspring-boot.run.profiles=postgres
```

## Module Layout (4 Modules)

- `spring-api-studio-autoconfigure/` — Auto-configuration (`OnApiStudioEnabledCondition`), single-pass SQL lexer/normalizer, N+1/Duplicate/Unbatched-DML/OSIV profiler, pure-JDK JDBC proxy, read-only `SqlExplainService`, MVC endpoint introspector, programmatic `StudioController`, and embedded zero-build UI assets under `src/main/resources/META-INF/spring-api-studio/`.
- `spring-api-studio-starter/` — Drop-in Maven starter dependency (`spring-webmvc`, no mandatory Tomcat lock-in).
- `spring-api-studio-test/` — CI/CD SQL Regression Gate library for JUnit 5 (`@AssertNoNPlusOne`, `@MaxSqlQueries`, `@AssertNoDuplicateQueries`, `@AssertNoOsiv`, `@SqlBudget`), `@DataJpaTest`/`@JdbcTest` slice auto-registration, `StudioMockMvcResultMatchers`, `SqlProfilerSession`, and zero-AssertJ `SqlTraceAssert`.
- `spring-api-studio-demo/` — Runnable Spring Boot 3 + JPA + H2/PostgreSQL + Security + springdoc demo application with 7 guided interactive practice labs.

## Running Verification

```bash
# Full build: unit tests, MockMvc slices, and Failsafe *IT (incl. Testcontainers PostgreSQL)
mvn -B clean verify

# If Docker is unavailable in your local environment, skip Failsafe *IT tests
mvn -B clean verify -DskipITs
```

`mvn -B clean verify` also enforces Java ≥ 17 / Maven ≥ 3.9 (`maven-enforcer-plugin`) and generates JaCoCo coverage reports.

## Coding Guidelines

1. Keep `spring-api-studio-autoconfigure` lightweight with **zero external UI build steps**, **no mandatory Tomcat dependency**, and **no external JDBC proxy libraries** (pure JDK dynamic proxy implementing `StudioProxyMarker` and `InfrastructureProxy`).
2. Maintain strict CSP compliance in the embedded UI: no inline `<script>` JS execution or inline `on*` event handlers, and always escape user/server content before injecting HTML.
3. Preserve all public visible JDBC interfaces (including `AutoCloseable`) and unwrap `InvocationTargetException` in dynamic proxies so original JDBC/Hibernate exceptions propagate cleanly.
4. Keep `spring-api-studio-test` free of hard runtime dependencies on AssertJ, Servlet API, and Spring WebMVC (isolate optional web lookups behind `ClassUtils.isPresent`).
5. Keep `mvn -B clean verify` green and include focused tests for new profiler rules, fail-safe properties, endpoints, or SQL assertions.

## Pull Request Process

1. Fork the repository and create a branch from `main` (e.g., `feat/batch-size-hints`).
2. Make focused changes with tests.
3. Run `mvn -B clean verify` locally.
4. Open a Pull Request describing the motivation, behavior change, and test results.
