# Contributing to Spring API Studio

Thank you for your interest in contributing to **Spring API Studio**!

## Development Setup

- **Java 17+** (tested on JDK 17 and JDK 21)
- **Maven 3.9+**

```bash
git clone https://github.com/nhdinhdev03/spring-api-studio.git
cd spring-api-studio

# Build all modules and run unit + integration tests
mvn -B clean verify

# Launch the zero-setup H2 demo app
mvn -pl spring-api-studio-demo spring-boot:run
```

Then open [http://localhost:8080/api-studio](http://localhost:8080/api-studio).

## Module Layout

- `spring-api-studio-autoconfigure/` — Auto-configuration, JDBC proxy profiler, endpoint introspector, REST controller, and embedded UI assets under `src/main/resources/META-INF/spring-api-studio/`.
- `spring-api-studio-starter/` — Drop-in Maven starter dependency.
- `spring-api-studio-demo/` — Runnable Spring Boot 3 + JPA + H2 + Security + springdoc demo application.

## Coding Guidelines

1. Keep `spring-api-studio-autoconfigure` lightweight with **zero external UI build steps** and **no external JDBC proxy libraries** (pure JDK dynamic proxy).
2. Always escape user/server content rendered in the embedded HTML UI to prevent XSS.
3. Unwrap `InvocationTargetException` in dynamic proxies so original JDBC/Hibernate exceptions propagate cleanly.
4. Keep `mvn -B clean verify` green and include tests for new profiler rules, auto-configuration properties, or endpoints.

## Pull Request Process

1. Fork the repository and create a branch from `main` (e.g., `feat/batch-size-hints`).
2. Make focused changes with tests.
3. Run `mvn -B clean verify` locally.
4. Open a Pull Request describing the motivation, behavior change, and test results.
