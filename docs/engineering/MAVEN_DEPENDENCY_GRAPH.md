# Maven Dependency Graph — Spring API Studio (`v0.3.0`)

Captured via `mvn -B -ntp dependency:tree` (Apache Maven `3.10.3`, Spring Boot parent `3.4.5`).

## Reactor Dependency Graph

```text
spring-api-studio-parent (pom)
├── spring-api-studio-autoconfigure (jar)
├── spring-api-studio-starter (jar) ──▶ spring-api-studio-autoconfigure
├── spring-api-studio-test (jar)    ──▶ spring-api-studio-autoconfigure
└── spring-api-studio-demo (jar)    ──▶ spring-api-studio-starter
                                    └── spring-api-studio-test (test)
```

No circular module dependencies exist.

## Dependency Tree Counts (Before → After)

| Module | `compile` | `optional` | `runtime` | `test` |
| :--- | :---: | :---: | :---: | :---: |
| `spring-api-studio-parent` | 0 → 0 | 0 → 0 | 0 → 0 | 0 → 0 |
| `spring-api-studio-autoconfigure` | **23 → 14** (-39.1%) | **8 → 3** (-62.5%) | 0 → 0 | **55 → 68** (+13) |
| `spring-api-studio-starter` | 26 → 26 | 0 → 0 | 0 → 0 | 0 → 0 |
| `spring-api-studio-test` | **18 → 17** (-1) | **4 → 2** (-50.0%) | 0 → 0 | **68 → 71** (+3) |
| `spring-api-studio-demo` | 69 → 69 | 0 → 0 | 12 → 12 | 27 → 27 |

## `spring-api-studio-autoconfigure` Compile & Optional Subtree (After)

```text
io.github.nhdinhdev03:spring-api-studio-autoconfigure:jar:0.3.0
+- org.springframework.boot:spring-boot-autoconfigure:jar:3.4.5:compile
|  \- org.springframework.boot:spring-boot:jar:3.4.5:compile
+- org.slf4j:slf4j-api:jar:2.0.17:compile
+- org.springframework:spring-webmvc:jar:6.2.6:compile (optional)
+- jakarta.servlet:jakarta.servlet-api:jar:6.0.0:compile (optional)
+- com.fasterxml.jackson.core:jackson-databind:jar:2.18.3:compile (optional)
```

Removed from `autoconfigure` compile/optional classpath: `spring-jdbc`, `spring-tx`, `spring-boot-starter-jdbc`, `spring-boot-starter`, `spring-boot-starter-logging`, `logback-classic`, `logback-core`, `log4j-to-slf4j`, `log4j-api`, `jul-to-slf4j`, `jakarta.annotation-api`, `snakeyaml`, `HikariCP`, and `spring-boot-configuration-processor` (retained via `<annotationProcessorPaths>`).

## `spring-api-studio-test` Compile & Optional Subtree (After)

```text
io.github.nhdinhdev03:spring-api-studio-test:jar:0.3.0
+- io.github.nhdinhdev03:spring-api-studio-autoconfigure:jar:0.3.0:compile
+- org.junit.jupiter:junit-jupiter-api:jar:5.11.4:compile
+- org.springframework:spring-test:jar:6.2.6:compile
+- jakarta.servlet:jakarta.servlet-api:jar:6.0.0:compile (optional)
+- org.springframework:spring-web:jar:6.2.6:compile (optional)
```

## Convergence & DependencyManagement Verification

- `maven-enforcer-plugin`: `RequireMavenVersion`, `RequireJavaVersion`, `DependencyConvergence`, and `BanDuplicatePomDependencyVersions` **PASSED** on all 5 modules.
- `mvn -B -ntp dependency:analyze-dep-mgt`: **0 mismatches** across all 5 modules.
