package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SqlNormalizerAndNPlusOneAnalyzerTest {

    @Test
    void normalizesLiteralsCommentsAndInClauses() {
        String sql = "/* comment */ SELECT * FROM dbo.order_items WHERE order_id = 42 AND status = 'PAID' AND code IN (1, 2, 3) -- tail";
        String normalized = SqlNormalizer.normalize(sql);

        assertThat(normalized).isEqualTo("SELECT * FROM dbo.order_items WHERE order_id = ? AND status = ? AND code IN (?)");
        assertThat(SqlNormalizer.extractOperation(sql)).isEqualTo("SELECT");
        assertThat(SqlNormalizer.extractTableName(sql, "SELECT")).isEqualTo("order_items");
    }

    @Test
    void extractsTableNameAcrossOperations() {
        assertThat(SqlNormalizer.extractTableName("INSERT INTO \"orders\" (id) VALUES (1)", "INSERT")).isEqualTo("orders");
        assertThat(SqlNormalizer.extractTableName("UPDATE public.products SET stock = 9 WHERE id = 1", "UPDATE")).isEqualTo("products");
        assertThat(SqlNormalizer.extractTableName("DELETE FROM order_items WHERE id = 5", "DELETE")).isEqualTo("order_items");
    }

    @Test
    void detectsRepeatedSelectAsNPlusOneAndFlagsSlowQueries() {
        List<SqlQueryEvent> raw = List.of(
                event(1, "SELECT * FROM customer_orders", "SELECT", "customer_orders", 4.2),
                event(2, "SELECT * FROM order_items WHERE order_id = 1", "SELECT", "order_items", 1.1),
                event(3, "SELECT * FROM order_items WHERE order_id = 2", "SELECT", "order_items", 1.3),
                event(4, "SELECT * FROM order_items WHERE order_id = 3", "SELECT", "order_items", 145.5)
        );

        NPlusOneAnalyzer.AnalysisResult result = NPlusOneAnalyzer.analyze(raw, 3, 100);

        assertThat(result.nPlusOneDetected()).isTrue();
        assertThat(result.slowQueryCount()).isEqualTo(1);
        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().get(0).tableName()).isEqualTo("order_items");
        assertThat(result.findings().get(0).executionCount()).isEqualTo(3);
        assertThat(result.findings().get(0).suggestion()).contains("JOIN FETCH");

        assertThat(result.queries().get(0).nPlusOneSuspect()).isFalse();
        assertThat(result.queries().get(1).nPlusOneSuspect()).isTrue();
        assertThat(result.queries().get(3).slow()).isTrue();
    }

    @Test
    void doesNotFlagBelowThresholdOrInserts() {
        List<SqlQueryEvent> raw = List.of(
                event(1, "SELECT * FROM order_items WHERE order_id = 1", "SELECT", "order_items", 1.0),
                event(2, "SELECT * FROM order_items WHERE order_id = 2", "SELECT", "order_items", 1.0),
                event(3, "INSERT INTO order_items (id) VALUES (1)", "INSERT", "order_items", 1.0),
                event(4, "INSERT INTO order_items (id) VALUES (2)", "INSERT", "order_items", 1.0),
                event(5, "INSERT INTO order_items (id) VALUES (3)", "INSERT", "order_items", 1.0)
        );

        NPlusOneAnalyzer.AnalysisResult result = NPlusOneAnalyzer.analyze(raw, 3, 100);

        assertThat(result.nPlusOneDetected()).isFalse();
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void capturesInlinesAndMasksSensitiveParameters() {
        StudioTraceContext ctx = new StudioTraceContext("param-test");
        ctx.recordSql(
                "SELECT id FROM users WHERE email = ? AND password = ?",
                1_500_000L,
                List.of("'alex@springstudio.dev'", "'superSecret123'"),
                0,
                true
        );

        SqlQueryEvent ev = ctx.snapshotEvents().get(0);
        assertThat(ev.parameters()).containsExactly("'alex@springstudio.dev'", "'***REDACTED***'");
        assertThat(ev.renderedSql())
                .isEqualTo("SELECT id FROM users WHERE email = 'alex@springstudio.dev' AND password = '***REDACTED***'");
    }

    private SqlQueryEvent event(int idx, String sql, String op, String table, double ms) {
        return new SqlQueryEvent(idx, sql, sql, List.of(), SqlNormalizer.normalize(sql), op, table, ms, 0, false, false);
    }
}
