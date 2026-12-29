# Performance Baseline — Spring API Studio (`v0.3.0`)

**Environment:** Windows 11, OpenJDK `17.0.12` (`--release 17`), Apache Maven `3.10.3`, H2 in-memory JDBC, `max-traces=200`.

## Profiler Runtime Overhead (`ProfilerOverheadBenchmarkTest`)

| Run | Direct (ms) | Proxied Untraced (ms) | Proxied Traced (ms) | Untraced Delta (µs/query) | Traced Delta (µs/query) | `SqlNormalizer` (ops/sec) | `StudioTraceStore` 32t / 6,400 ops (ms) |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Baseline `clean verify` | 22.10 | 27.78 | 308.87 | 2.84 | 143.38 | 5,739 | 32.02 |
| Baseline `test -T 1C` | 32.31 | 37.41 | 418.39 | 2.55 | 193.04 | 3,809 | 33.55 |
| Post-change `clean test -T 1C` | 22.61 | 25.85 | 288.11 | **1.62** | **132.75** | **5,578** | **31.87** |

*Note:* Variance between sequential and parallel (`-T 1C`) runs reflects normal CPU contention on the host machine, not import-count changes. In all runs, untraced hot-path overhead stays in the **1.6–2.8 µs/query** range (single `ThreadLocal` lookup returning `null`).

## Build & Packaging Performance

| Command | Result | Wall Time |
| :--- | :--- | ---: |
| Baseline `mvn -B -ntp clean verify` (stopped at `autoconfigure` Failsafe due to no Docker daemon) | 70/70 unit OK, `PostgresProfilerIT` env error | 38.2 s (Maven) |
| Baseline `mvn -B -ntp test -T 1C` | 86/86 PASS | 1m 14s |
| Post-change `mvn -B -ntp clean test -T 1C` (with new Enforcer convergence rules) | 86/86 PASS | 1m 14s |
| Post-change `mvn -B -ntp -Prelease package "-DskipTests" "-Dgpg.skip=true"` | 5/5 SUCCESS (JAR + sources + javadoc) | 32.7 s |

## Frontend Payload

- Core interactive playground payload (excluding `social-preview.png`): **323.8 KB** (`index.html` 31.5 KB, `app.css` 55.7 KB, `app.js` 122.8 KB, `playground.css` 1.7 KB, `playground-runtime.js` 111.8 KB, `favicon.svg` 0.3 KB).

## Methodology Note

No JMH harness was added because `ProfilerOverheadBenchmarkTest` already provides repeatable regression measurements without introducing extra test dependencies.
