package io.github.nhdinhdev03.apistudio.profiler;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class ProfilerOverheadBenchmarkTest {

    private static final int WARMUP_QUERIES = 500;
    private static final int MEASURED_QUERIES = 2_000;

    @AfterEach
    void cleanup() {
        StudioTraceContextHolder.clear();
    }

    @Test
    void measuresJdbcProxyNormalizerAndTraceStoreBenchmarks() throws Exception {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl("jdbc:h2:mem:bench_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1");
        cfg.setUsername("sa");
        cfg.setMaximumPoolSize(4);

        try (HikariDataSource raw = new HikariDataSource(cfg)) {
            try (Connection c = raw.getConnection(); Statement s = c.createStatement()) {
                s.execute("CREATE TABLE bench_items (id INT PRIMARY KEY, name VARCHAR(64))");
                s.execute("INSERT INTO bench_items (id, name) VALUES (1, 'alpha'), (2, 'beta')");
            }

            StudioDataSourceProxyPostProcessor bpp = new StudioDataSourceProxyPostProcessor();
            DataSource proxied = (DataSource) bpp.postProcessAfterInitialization(raw, "benchDs");

            // Warmup all three paths
            runQueries(raw, WARMUP_QUERIES);
            runQueries(proxied, WARMUP_QUERIES);
            StudioTraceContext warmupCtx = new StudioTraceContext("warmup", WARMUP_QUERIES + 50);
            StudioTraceContextHolder.set(warmupCtx);
            runQueries(proxied, WARMUP_QUERIES);
            StudioTraceContextHolder.clear();

            // 1. Direct JDBC baseline
            long directNanos = runQueries(raw, MEASURED_QUERIES);

            // 2. Proxied untraced (hot path when tracing OFF)
            long untracedNanos = runQueries(proxied, MEASURED_QUERIES);

            // 3. Proxied traced (full capture, masking, origin stack walk, row counting)
            StudioTraceContext tracedCtx = new StudioTraceContext("bench-traced", MEASURED_QUERIES + 50);
            StudioTraceContextHolder.set(tracedCtx);
            long tracedNanos = runQueries(proxied, MEASURED_QUERIES);
            StudioTraceContextHolder.clear();

            double directMs = directNanos / 1_000_000.0;
            double untracedMs = untracedNanos / 1_000_000.0;
            double tracedMs = tracedNanos / 1_000_000.0;
            double untracedPerQueryUs = (untracedNanos - directNanos) / (MEASURED_QUERIES * 1_000.0);
            double tracedPerQueryUs = (tracedNanos - directNanos) / (MEASURED_QUERIES * 1_000.0);

            System.out.printf(
                    "BENCHMARK_RESULT: jdbc_queries=%d direct_ms=%.2f proxied_untraced_ms=%.2f proxied_traced_ms=%.2f untraced_delta_us_per_query=%.2f traced_delta_us_per_query=%.2f%n",
                    MEASURED_QUERIES, directMs, untracedMs, tracedMs, untracedPerQueryUs, tracedPerQueryUs
            );

            assertThat(tracedCtx.snapshotEvents()).hasSize(MEASURED_QUERIES);
            assertThat(untracedMs).isLessThan(Math.max(directMs * 10.0, 1500.0));

            // 4. SqlNormalizer throughput on complex ~2KB SQL
            String complexSql = buildComplex2KbSql();
            for (int i = 0; i < 200; i++) {
                SqlNormalizer.normalize(complexSql);
            }
            int normIterations = 2_000;
            long normStart = System.nanoTime();
            for (int i = 0; i < normIterations; i++) {
                SqlNormalizer.normalize(complexSql);
            }
            double normMs = (System.nanoTime() - normStart) / 1_000_000.0;
            double opsPerSec = normIterations / (normMs / 1_000.0);
            System.out.printf(
                    "BENCHMARK_RESULT: sql_normalizer_len=%d iterations=%d total_ms=%.2f ops_per_sec=%.0f%n",
                    complexSql.length(), normIterations, normMs, opsPerSec
            );
            assertThat(complexSql.length()).isGreaterThanOrEqualTo(1_800);

            // 5. StudioTraceStore 32-thread contention
            StudioTraceStore store = new StudioTraceStore(200);
            int threads = 32;
            int opsPerThread = 200;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            long storeStart;
            try {
                for (int t = 0; t < threads; t++) {
                    final int tid = t;
                    futures.add(pool.submit(() -> {
                        start.await();
                        for (int i = 0; i < opsPerThread; i++) {
                            store.record(new ApiTraceRecord(
                                    "b-" + tid + "-" + i, "GET", "/b", null, 200, 1.0,
                                    "2026-12-28T00:00:00Z", 0, 0.0, 0, false, List.of(), List.of()
                            ));
                            if ((i & 7) == 0) {
                                store.listRecent(50);
                            }
                        }
                        return null;
                    }));
                }
                storeStart = System.nanoTime();
                start.countDown();
                for (Future<?> f : futures) {
                    f.get(15, TimeUnit.SECONDS);
                }
            } finally {
                pool.shutdownNow();
                pool.awaitTermination(5, TimeUnit.SECONDS);
            }
            double storeMs = (System.nanoTime() - storeStart) / 1_000_000.0;
            System.out.printf(
                    "BENCHMARK_RESULT: trace_store_threads=%d total_ops=%d total_ms=%.2f retained=%d%n",
                    threads, threads * opsPerThread, storeMs, store.listRecent(200).size()
            );
            assertThat(store.listRecent(200)).hasSize(200);
        }
    }

    private long runQueries(DataSource ds, int count) throws Exception {
        long start = System.nanoTime();
        try (Connection conn = ds.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT name FROM bench_items WHERE id = ?")) {
            for (int i = 0; i < count; i++) {
                ps.setInt(1, (i & 1) + 1);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        rs.getString(1);
                    }
                }
            }
        }
        return System.nanoTime() - start;
    }

    private String buildComplex2KbSql() {
        StringBuilder sb = new StringBuilder(2400);
        sb.append("/* benchmark /* nested comment */ */ WITH active_orders AS (SELECT o.id, o.customer_id FROM customer_orders o WHERE o.status IN (");
        for (int i = 0; i < 60; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append("'STATUS_").append(i).append("'");
        }
        sb.append(") AND o.created_at >= '2026-01-01') SELECT ao.id, p.sku, p.name, oi.quantity FROM active_orders ao ");
        sb.append("JOIN order_items oi ON oi.order_id = ao.id JOIN products p ON p.sku = oi.sku WHERE p.id IN (");
        for (int i = 0; i < 180; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(i + 1);
        }
        sb.append(") AND oi.unit_price >= 19.99 AND oi.note != 'O''Reilly -- literal ?' ");
        sb.append("AND p.category = ANY(ARRAY['Keyboards', 'Audio', 'Monitors', 'Accessories', 'Peripherals']) ");
        sb.append("AND p.extra_flags = 0xFF AND p.ratio > 1.25e-2 AND p.delta > -10 ");
        sb.append("ORDER BY ao.id DESC LIMIT 50 OFFSET 0 -- trailing comment");
        // Pad cleanly inside WHERE clause if needed to cross ~2KB
        while (sb.length() < 2048) {
            sb.append(" /* pad */");
        }
        return sb.toString();
    }
}
