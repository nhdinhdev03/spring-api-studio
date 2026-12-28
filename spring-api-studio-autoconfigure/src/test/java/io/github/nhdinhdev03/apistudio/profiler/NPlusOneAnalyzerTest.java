package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.DuplicateQueryFinding;
import io.github.nhdinhdev03.apistudio.model.NPlusOneFinding;
import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NPlusOneAnalyzerTest {

    @Test
    void detectsRepeatedSelectWithDistinctParamsAsNPlusOneAndPreservesOrigin() {
        List<SqlQueryEvent> raw = List.of(
                event(1, "SELECT * FROM customer_orders", "SELECT", "customer_orders", 4.2, 0, "OrderService.java:20", false),
                event(2, "SELECT * FROM order_items WHERE order_id = 1", "SELECT", "order_items", 1.1, 0, "OrderService.java:25", false),
                event(3, "SELECT * FROM order_items WHERE order_id = 2", "SELECT", "order_items", 1.3, 0, "OrderService.java:25", false),
                event(4, "SELECT * FROM order_items WHERE order_id = 3", "SELECT", "order_items", 145.5, 0, "OrderService.java:25", false)
        );

        NPlusOneAnalyzer.AnalysisResult result = NPlusOneAnalyzer.analyze(raw, 3, 2, 100);

        assertThat(result.nPlusOneDetected()).isTrue();
        assertThat(result.duplicateQueryCount()).isZero();
        assertThat(result.slowQueryCount()).isEqualTo(1);
        assertThat(result.findings()).hasSize(1);

        NPlusOneFinding finding = result.findings().get(0);
        assertThat(finding.category()).isEqualTo("N_PLUS_ONE");
        assertThat(finding.tableName()).isEqualTo("order_items");
        assertThat(finding.executionCount()).isEqualTo(3);
        assertThat(finding.origin()).isEqualTo("OrderService.java:25");
        assertThat(finding.suggestion()).contains("JOIN FETCH");

        assertThat(result.queries().get(0).nPlusOneSuspect()).isFalse();
        assertThat(result.queries().get(1).nPlusOneSuspect()).isTrue();
        assertThat(result.queries().get(3).slow()).isTrue();
    }

    @Test
    void classifiesIdenticalRepeatedSelectAsDuplicateNotNPlusOne() {
        List<SqlQueryEvent> raw = List.of(
                event(1, "SELECT id FROM products WHERE category = 'Keyboards'", "SELECT", "products", 2.0, 0, "CatalogService.java:18", false),
                event(2, "SELECT id FROM products WHERE category = 'Keyboards'", "SELECT", "products", 1.5, 0, "CatalogService.java:18", false),
                event(3, "SELECT id FROM products WHERE category = 'Keyboards'", "SELECT", "products", 1.5, 0, "CatalogService.java:18", false)
        );

        NPlusOneAnalyzer.AnalysisResult result = NPlusOneAnalyzer.analyze(raw, 3, 2, 100);

        assertThat(result.nPlusOneDetected()).isFalse();
        assertThat(result.findings()).isEmpty();
        assertThat(result.duplicateQueryCount()).isEqualTo(2);
        assertThat(result.duplicateFindings()).hasSize(1);

        DuplicateQueryFinding dup = result.duplicateFindings().get(0);
        assertThat(dup.executionCount()).isEqualTo(3);
        assertThat(dup.tableName()).isEqualTo("products");
        assertThat(dup.origin()).isEqualTo("CatalogService.java:18");
        assertThat(result.queries()).allMatch(SqlQueryEvent::duplicateExact);
    }

    @Test
    void detectsUnbatchedDmlAndIgnoresBatchedDml() {
        List<SqlQueryEvent> raw = List.of(
                event(1, "INSERT INTO audit_log (msg) VALUES ('a')", "INSERT", "audit_log", 1.0, 0, "AuditService.java:40", false),
                event(2, "INSERT INTO audit_log (msg) VALUES ('b')", "INSERT", "audit_log", 1.0, 0, "AuditService.java:40", false),
                event(3, "INSERT INTO audit_log (msg) VALUES ('c')", "INSERT", "audit_log", 1.0, 0, "AuditService.java:40", false),
                event(4, "INSERT INTO batched_log (msg) VALUES ('x')", "INSERT", "batched_log", 1.0, 5, "BatchService.java:12", false),
                event(5, "INSERT INTO batched_log (msg) VALUES ('y')", "INSERT", "batched_log", 1.0, 5, "BatchService.java:12", false),
                event(6, "INSERT INTO batched_log (msg) VALUES ('z')", "INSERT", "batched_log", 1.0, 5, "BatchService.java:12", false)
        );

        NPlusOneAnalyzer.AnalysisResult result = NPlusOneAnalyzer.analyze(raw, 3, 2, 100);

        assertThat(result.nPlusOneDetected()).isFalse();
        assertThat(result.findings()).hasSize(1);
        NPlusOneFinding finding = result.findings().get(0);
        assertThat(finding.category()).isEqualTo("UNBATCHED_DML");
        assertThat(finding.tableName()).isEqualTo("audit_log");
        assertThat(finding.executionCount()).isEqualTo(3);
        assertThat(finding.origin()).isEqualTo("AuditService.java:40");
    }

    @Test
    void detectsOsivLazyLoadAndOrdersMultipleFindings() {
        List<SqlQueryEvent> raw = List.of(
                event(1, "SELECT * FROM items WHERE order_id = 1", "SELECT", "items", 1.0, 0, "OrderController.java:10", false),
                event(2, "SELECT * FROM items WHERE order_id = 2", "SELECT", "items", 1.0, 0, "OrderController.java:10", false),
                event(3, "SELECT * FROM items WHERE order_id = 3", "SELECT", "items", 1.0, 0, "OrderController.java:10", false),
                event(4, "DELETE FROM temp_rows WHERE id = 1", "DELETE", "temp_rows", 1.0, 0, "CleanupJob.java:9", false),
                event(5, "DELETE FROM temp_rows WHERE id = 2", "DELETE", "temp_rows", 1.0, 0, "CleanupJob.java:9", false),
                event(6, "DELETE FROM temp_rows WHERE id = 3", "DELETE", "temp_rows", 1.0, 0, "CleanupJob.java:9", false),
                event(7, "SELECT * FROM profiles WHERE user_id = 7", "SELECT", "profiles", 2.0, 0, "UserDto.java:33", true)
        );

        NPlusOneAnalyzer.AnalysisResult result = NPlusOneAnalyzer.analyze(raw, 3, 2, 100);

        assertThat(result.nPlusOneDetected()).isTrue();
        assertThat(result.osivQueryCount()).isEqualTo(1);
        assertThat(result.findings()).extracting(NPlusOneFinding::category)
                .containsExactly("N_PLUS_ONE", "UNBATCHED_DML", "OSIV_LAZY_LOAD");
        assertThat(result.findings().get(2).origin()).isEqualTo("UserDto.java:33");
    }

    @Test
    void roundsDurationBeforeEvaluatingSlowThreshold() {
        List<SqlQueryEvent> raw = List.of(
                event(1, "SELECT 1", "SELECT", "dual", 99.996, 0, null, false),
                event(2, "SELECT 2", "SELECT", "dual", 99.994, 0, null, false)
        );

        NPlusOneAnalyzer.AnalysisResult result = NPlusOneAnalyzer.analyze(raw, 3, 2, 100);

        assertThat(result.slowQueryCount()).isEqualTo(1);
        assertThat(result.queries().get(0).durationMs()).isEqualTo(100.0);
        assertThat(result.queries().get(0).slow()).isTrue();
        assertThat(result.queries().get(1).durationMs()).isEqualTo(99.99);
        assertThat(result.queries().get(1).slow()).isFalse();
    }

    @Test
    void threeArgOverloadMatchesFourArgDefaultDuplicateThreshold() {
        List<SqlQueryEvent> raw = List.of(
                event(1, "SELECT * FROM cfg WHERE k = 'a'", "SELECT", "cfg", 0.5, 0, null, false),
                event(2, "SELECT * FROM cfg WHERE k = 'a'", "SELECT", "cfg", 0.5, 0, null, false)
        );

        NPlusOneAnalyzer.AnalysisResult result = NPlusOneAnalyzer.analyze(raw, 3, 100);
        assertThat(result.duplicateQueryCount()).isEqualTo(1);
        assertThat(result.duplicateFindings()).hasSize(1);
    }

    private SqlQueryEvent event(
            int idx,
            String sql,
            String op,
            String table,
            double ms,
            int batchSize,
            String origin,
            boolean osiv
    ) {
        return new SqlQueryEvent(
                idx,
                sql,
                sql,
                List.of(),
                SqlNormalizer.normalize(sql),
                op,
                table,
                ms,
                batchSize,
                false,
                false,
                false,
                -1L,
                origin,
                origin == null ? List.of() : List.of(origin),
                osiv,
                false,
                null
        );
    }
}
