package io.github.nhdinhdev03.apistudio.test;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContext;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SqlProfilerSessionAndAssertTest {

    @AfterEach
    void cleanup() {
        StudioTraceContextHolder.clear();
    }

    @Test
    void capturesRunnableSupplierCustomThresholdsAndReset() {
        ApiTraceRecord runnableTrace = SqlProfilerSession.capture(() -> {
            StudioTraceContextHolder.recordSql("SELECT 1", 500_000L);
            StudioTraceContextHolder.recordSql("INSERT INTO logs (msg) VALUES ('x')", 200_000L);
        });
        SqlTraceAssert.assertThat(runnableTrace)
                .hasNoNPlusOne()
                .hasNoDuplicateQueries()
                .hasNoOsiv()
                .hasQueryCountAtMost(2)
                .hasSelectCountAtMost(1)
                .hasNoSlowQueries(10)
                .hasTotalSqlTimeAtMost(10.0)
                .hasNoFailedQueries();

        SqlProfilerSession.CaptureResult<String> supplierResult = SqlProfilerSession.capture(() -> {
            StudioTraceContextHolder.recordSql("SELECT id FROM t WHERE id = 1", 100_000L);
            SqlProfilerSession.reset();
            StudioTraceContextHolder.recordSql("SELECT id FROM t WHERE id = 2", 100_000L);
            return "hello";
        });
        assertThat(supplierResult.value()).isEqualTo("hello");
        assertThat(supplierResult.trace().sqlCount()).isEqualTo(1);

        // Custom thresholds: threshold=2 triggers N+1 on 2 distinct SELECTs
        ApiTraceRecord customTrace = SqlProfilerSession.capture(() -> {
            StudioTraceContextHolder.recordSql("SELECT id FROM t WHERE id = 1", 100_000L);
            StudioTraceContextHolder.recordSql("SELECT id FROM t WHERE id = 2", 100_000L);
        }, 2, 2, 100);
        assertThat(customTrace.nPlusOneDetected()).isTrue();
    }

    @Test
    void reportsClearAssertionFailuresForEverySqlTraceAssertMethod() {
        assertThatThrownBy(() -> SqlTraceAssert.assertThat(null))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("non-null");

        ApiTraceRecord failingTrace = SqlProfilerSession.capture(() -> {
            StudioTraceContext ctx = StudioTraceContextHolder.get();
            ctx.recordSql("SELECT * FROM items WHERE id = 1", 150_000_000L, Map.of(), 0, true, 1L, "Repo.java:10", List.of(), false, false, null);
            ctx.recordSql("SELECT * FROM items WHERE id = 2", 1_000_000L, Map.of(), 0, true, 1L, "Repo.java:10", List.of(), false, false, null);
            ctx.recordSql("SELECT * FROM items WHERE id = 3", 1_000_000L, Map.of(), 0, true, 1L, "Repo.java:10", List.of(), false, false, null);
            ctx.recordSql("SELECT * FROM cfg WHERE k = 'x'", 1_000_000L, Map.of(), 0, true, 1L, "Cfg.java:5", List.of(), false, false, null);
            ctx.recordSql("SELECT * FROM cfg WHERE k = 'x'", 1_000_000L, Map.of(), 0, true, 1L, "Cfg.java:5", List.of(), false, false, null);
            ctx.recordSql("SELECT * FROM bio WHERE uid = 1", 1_000_000L, Map.of(), 0, true, 1L, "View.java:3", List.of(), true, false, null);
            ctx.recordSql("SELECT * FROM bad_table", 1_000_000L, Map.of(), 0, true, -1L, "Bad.java:9", List.of(), false, true, "table not found");
        });

        SqlTraceAssert a = SqlTraceAssert.assertThat(failingTrace);
        assertThatThrownBy(a::hasNoNPlusOne).isInstanceOf(AssertionError.class).hasMessageContaining("items");
        assertThatThrownBy(a::hasNoDuplicateQueries).isInstanceOf(AssertionError.class).hasMessageContaining("cfg");
        assertThatThrownBy(a::hasNoOsiv).isInstanceOf(AssertionError.class).hasMessageContaining("bio");
        assertThatThrownBy(() -> a.hasQueryCountAtMost(2)).isInstanceOf(AssertionError.class).hasMessageContaining("expected <= 2");
        assertThatThrownBy(() -> a.hasSelectCountAtMost(2)).isInstanceOf(AssertionError.class).hasMessageContaining("SELECT");
        assertThatThrownBy(() -> a.hasNoSlowQueries(100)).isInstanceOf(AssertionError.class).hasMessageContaining("Slow SQL");
        assertThatThrownBy(() -> a.hasTotalSqlTimeAtMost(10.0)).isInstanceOf(AssertionError.class).hasMessageContaining("execution time");
        assertThatThrownBy(a::hasNoFailedQueries).isInstanceOf(AssertionError.class).hasMessageContaining("Failed SQL");
    }
}
