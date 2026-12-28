package io.github.nhdinhdev03.apistudio.profiler;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.SqlExplainResult;
import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class PostgresProfilerIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @AfterEach
    void cleanup() {
        StudioTraceContextHolder.clear();
    }

    @Test
    void profilesRealPostgresParamBindingMaskingBatchNPlusOneExplainJsonAndCleanShutdown() throws Exception {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(POSTGRES.getJdbcUrl());
        config.setUsername(POSTGRES.getUsername());
        config.setPassword(POSTGRES.getPassword());
        config.setMaximumPoolSize(4);

        HikariDataSource raw = new HikariDataSource(config);
        StudioDataSourceProxyPostProcessor bpp = new StudioDataSourceProxyPostProcessor();
        DataSource proxied = (DataSource) bpp.postProcessAfterInitialization(raw, "postgresDs");

        try (Connection setup = raw.getConnection(); Statement st = setup.createStatement()) {
            st.execute("CREATE TABLE pg_users (id INT PRIMARY KEY, email VARCHAR(128), password_hash VARCHAR(128))");
            st.execute("CREATE TABLE pg_orders (id INT PRIMARY KEY, user_id INT, note VARCHAR(64))");
        }

        StudioTraceContext ctx = new StudioTraceContext("pg-it-trace");
        StudioTraceContextHolder.set(ctx);

        try (Connection conn = proxied.getConnection()) {
            conn.setAutoCommit(false);

            // Masked INSERT with password_hash
            try (PreparedStatement insUser = conn.prepareStatement(
                    "INSERT INTO pg_users (id, email, password_hash) VALUES (?, ?, ?)")) {
                insUser.setInt(1, 1);
                insUser.setString(2, "alice@pg.test");
                insUser.setString(3, "super-secret-pg-hash");
                insUser.executeUpdate();
            }

            // Batched INSERT into pg_orders
            try (PreparedStatement batch = conn.prepareStatement(
                    "INSERT INTO pg_orders (id, user_id, note) VALUES (?, ?, ?)")) {
                for (int i = 1; i <= 3; i++) {
                    batch.setInt(1, i);
                    batch.setInt(2, 1);
                    batch.setString(3, "order-" + i);
                    batch.addBatch();
                }
                batch.executeBatch();
            }

            // N+1 SELECTs
            for (int i = 1; i <= 3; i++) {
                try (PreparedStatement q = conn.prepareStatement(
                        "SELECT id, note FROM pg_orders WHERE id = ?")) {
                    q.setInt(1, i);
                    try (ResultSet rs = q.executeQuery()) {
                        assertThat(rs.next()).isTrue();
                    }
                }
            }

            // Unindexed query for Seq Scan EXPLAIN verification
            try (PreparedStatement scan = conn.prepareStatement(
                    "SELECT id, note FROM pg_orders WHERE note = ?")) {
                scan.setString(1, "order-1");
                try (ResultSet rs = scan.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                }
            }

            conn.commit();
        }

        List<SqlQueryEvent> rawEvents = ctx.snapshotEvents();
        assertThat(rawEvents).hasSize(6);

        SqlQueryEvent insertUser = rawEvents.get(0);
        assertThat(insertUser.parameters()).containsExactly("1", "'alice@pg.test'", "'***REDACTED***'");
        assertThat(insertUser.renderedSql()).doesNotContain("super-secret-pg-hash");

        SqlQueryEvent batchInsert = rawEvents.get(1);
        assertThat(batchInsert.batchSize()).isEqualTo(3);
        assertThat(batchInsert.rowCount()).isEqualTo(3L);

        NPlusOneAnalyzer.AnalysisResult analysis = NPlusOneAnalyzer.analyze(rawEvents, 3, 2, 100);
        assertThat(analysis.nPlusOneDetected()).isTrue();
        assertThat(analysis.findings()).hasSize(1);
        assertThat(analysis.findings().get(0).tableName()).isEqualTo("pg_orders");

        StudioTraceStore store = new StudioTraceStore(10);
        store.record(new ApiTraceRecord(
                ctx.getTraceId(), "GET", "/pg/orders", null, 200, 12.0, ctx.getStartedAt().toString(),
                analysis.queries().size(), analysis.totalSqlMs(), analysis.slowQueryCount(),
                analysis.nPlusOneDetected(), analysis.findings(), analysis.queries(),
                analysis.duplicateQueryCount(), analysis.duplicateFindings(),
                ctx.getTotalExecutedSqlCount(), ctx.isSqlTruncated(),
                ctx.getTotalConnectionWaitMs(), ctx.getConnectionAcquisitions(),
                ctx.getTransactionCommits(), ctx.getTransactionRollbacks(),
                analysis.osivQueryCount(), false
        ));

        SqlExplainService explainService = new SqlExplainService(proxied, store, true, false, 5);
        SqlExplainResult pkPlan = explainService.explain("pg-it-trace", 3);
        assertThat(pkPlan.dialect()).isEqualTo("postgresql");
        assertThat(pkPlan.format()).isEqualTo("json");
        assertThat(pkPlan.rawPlan()).contains("Index Scan").contains("pg_orders_pkey");
        assertThat(pkPlan.fullTableScanDetected()).isFalse();
        assertThat(pkPlan.estimatedCost()).isNotNull();

        SqlExplainResult scanPlan = explainService.explain("pg-it-trace", 6);
        assertThat(scanPlan.dialect()).isEqualTo("postgresql");
        assertThat(scanPlan.format()).isEqualTo("json");
        assertThat(scanPlan.rawPlan()).contains("Seq Scan").contains("pg_orders");
        assertThat(scanPlan.fullTableScanDetected()).isTrue();
        assertThat(scanPlan.estimatedCost()).isNotNull();

        // Verify clean HikariCP shutdown via proxied AutoCloseable
        ((AutoCloseable) proxied).close();
        assertThat(raw.isClosed()).isTrue();
    }
}
