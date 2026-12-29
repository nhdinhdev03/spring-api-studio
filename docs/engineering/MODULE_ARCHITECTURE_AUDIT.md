# Module Architecture Audit — Spring API Studio (`v0.3.0`)

## Target vs Actual Responsibility Alignment

| Module | Status | Assessment |
| :--- | :--- | :--- |
| `spring-api-studio-autoconfigure` | PASS (improved) | Owns auto-configuration, properties, endpoint discovery, SQL profiler, trace store, controller, and static UI. No longer leaks `spring-jdbc`/`HikariCP`/`logback`/`snakeyaml` onto its compile/optional classpath. |
| `spring-api-studio-starter` | PASS | Pure aggregator with `META-INF/spring.provides` and documented marker class `SpringApiStudioStarter` (required for Maven Central Javadoc). Zero duplicate logic. |
| `spring-api-studio-test` | PASS (improved) | Owns JUnit 5 extension, SQL assertions, MockMvc matchers, and `ContextCustomizerFactory`. Optional `spring-boot-test` and `assertj-core` removed; `spring-webmvc` narrowed to `spring-web`. Not a compile/runtime dependency of `starter` or `autoconfigure`. |
| `spring-api-studio-demo` | PASS | Completely isolated from reusable library modules (`maven.deploy.skip=true`, `skipPublishing=true` in `-Prelease`). |

## Architectural Checks

- **Circular dependencies:** None.
- **Test leakage into production:** None (`spring-api-studio-test` is `test`-scoped in `demo` and unreferenced by `autoconfigure`/`starter`).
- **Auto-configuration audit:**
  - `AutoConfiguration.imports` registers only `ApiStudioAutoConfiguration`.
  - `@ConditionalOnClass({Servlet.class, DispatcherServlet.class, RequestMappingHandlerMapping.class})`, `@ConditionalOnWebApplication(type = SERVLET)`, and `@ConditionalOnApiStudioEnabled` gate activation cleanly.
  - `SqlProfilerConfiguration` is a `static` nested `@Configuration(proxyBeanMethods = false)` using `Binder.get(environment)` so `StudioDataSourceProxyPostProcessor` avoids premature bean initialization.
  - Programmatic route registration (`SmartInitializingSingleton` + `WeakHashMap`) handles `server.servlet.context-path` and custom paths cleanly across Tomcat, Jetty, and Undertow.
- **JPMS evaluation:** Deferred. Spring Boot 3.4 starter consumers overwhelmingly run on the classpath; adding `module-info.java` offers no measurable benefit here and risks breaking optional dependencies.

## Deferred Minor Finding

- `META-INF/additional-spring-configuration-metadata.json` (183 lines) duplicates all **25** properties already generated in `META-INF/spring-configuration-metadata.json` (**26** generated properties total; only `spring.api-studio.scenarios` is generated-only). The only unique content in `additional-spring-configuration-metadata.json` is the **2** `hints` entries (`blocked-profiles`, `exclude-paths`). Safe cleanup candidate for a future PR after confirming IDE hint parity.
