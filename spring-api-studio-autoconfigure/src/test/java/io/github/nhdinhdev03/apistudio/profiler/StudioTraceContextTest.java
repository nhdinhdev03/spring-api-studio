package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class StudioTraceContextTest {

    @Test
    void preservesExactOneBasedSparseMapWithoutIndexShift() {
        StudioTraceContext ctx = new StudioTraceContext("sparse-test");
        Map<Integer, String> sparse = new LinkedHashMap<>();
        sparse.put(1, "'alice@example.com'");
        sparse.put(3, "'s3cr3t'");

        ctx.recordSql(
                "SELECT id FROM users WHERE email = ? AND tenant = ? AND password = ?",
                1_000_000L,
                sparse,
                0,
                true,
                1L,
                "UserRepo.java:14",
                List.of("com.example.UserRepo#find(UserRepo.java:14)"),
                false,
                false,
                null
        );

        SqlQueryEvent event = ctx.snapshotEvents().get(0);
        assertThat(event.parameters()).containsExactly("'alice@example.com'", "?", "'***REDACTED***'");
        assertThat(event.renderedSql())
                .isEqualTo("SELECT id FROM users WHERE email = 'alice@example.com' AND tenant = ? AND password = '***REDACTED***'");
    }

    @Test
    void masksPositionalMultiRowInsertColumns() {
        StudioTraceContext ctx = new StudioTraceContext("insert-mask");
        ctx.recordSql(
                "INSERT INTO users (email, password_hash, role) VALUES (?, ?, ?), (?, ?, ?)",
                2_000_000L,
                List.of("'a@ex.com'", "'hash1'", "'USER'", "'b@ex.com'", "'hash2'", "'ADMIN'"),
                0,
                true
        );

        SqlQueryEvent event = ctx.snapshotEvents().get(0);
        assertThat(event.parameters()).containsExactly(
                "'a@ex.com'", "'***REDACTED***'", "'USER'",
                "'b@ex.com'", "'***REDACTED***'", "'ADMIN'"
        );
    }

    @Test
    void masksSuffixedQuotedAliasedPredicatesAcrossOperatorsAndCasts() {
        StudioTraceContext ctx = new StudioTraceContext("predicate-mask");
        String sql = "SELECT id FROM users u1_0 WHERE u1_0.user_password_hash = ? "
                + "AND \"secret_key\" != ? "
                + "AND `api_key` <> ? "
                + "AND u1_0.refresh_token LIKE ? "
                + "AND u1_0.client_secret ILIKE ? "
                + "AND u1_0.access_token IN (?, ?) "
                + "AND LOWER(u1_0.passwd) = LOWER(?) "
                + "AND u1_0.user_token = CAST(? AS text) "
                + "AND u1_0.display_name = ?";
        ctx.recordSql(
                sql,
                1_000_000L,
                List.of("'p1'", "'s2'", "'k3'", "'t4'", "'c5'", "'a6'", "'a7'", "'pw8'", "'ut9'", "'visible'"),
                0,
                true
        );

        SqlQueryEvent event = ctx.snapshotEvents().get(0);
        assertThat(event.parameters()).containsExactly(
                "'***REDACTED***'", "'***REDACTED***'", "'***REDACTED***'",
                "'***REDACTED***'", "'***REDACTED***'", "'***REDACTED***'",
                "'***REDACTED***'", "'***REDACTED***'", "'***REDACTED***'",
                "'visible'"
        );
    }

    @Test
    void masksJwtBcryptArgon2AndBearerValuesRegardlessOfColumnName() {
        StudioTraceContext ctx = new StudioTraceContext("value-fallback");
        ctx.recordSql(
                "INSERT INTO audit_values (c1, c2, c3, c4, c5) VALUES (?, ?, ?, ?, ?)",
                500_000L,
                List.of(
                        "'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signaturevalue'",
                        "'$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy'",
                        "'$argon2id$v=19$m=65536,t=3,p=4$salt$hashvalue'",
                        "'Bearer abcdefgh123456'",
                        "'plain-note'"
                ),
                0,
                true
        );

        SqlQueryEvent event = ctx.snapshotEvents().get(0);
        assertThat(event.parameters()).containsExactly(
                "'***REDACTED***'", "'***REDACTED***'", "'***REDACTED***'", "'***REDACTED***'", "'plain-note'"
        );
    }

    @Test
    void skipsQuestionMarksInsideLiteralsCommentsAndPostgresJsonbOperatorWhenInlining() {
        StudioTraceContext ctx = new StudioTraceContext("inline-safety");
        ctx.recordSql(
                "SELECT 'what?' AS q FROM docs WHERE meta ?? 'k' -- ignore ?\n/* ? */ AND id = ?",
                100_000L,
                List.of("42"),
                0,
                true
        );

        SqlQueryEvent event = ctx.snapshotEvents().get(0);
        assertThat(event.renderedSql()).isEqualTo("SELECT 'what?' AS q FROM docs WHERE meta ?? 'k' /* ? */ AND id = 42");
    }

    @Test
    void truncatesQuotedAndUnquotedParametersSafelyWithBalancedQuotes() {
        StudioTraceContext ctx = new StudioTraceContext("truncation");
        String longQuoted = "'" + "a".repeat(120) + "'";
        String longUnquoted = "1".repeat(120);
        String quoteBoundary = "'" + "x".repeat(78) + "''end'";

        ctx.recordSql(
                "SELECT * FROM t WHERE c1 = ? AND c2 = ? AND c3 = ?",
                100_000L,
                List.of(longQuoted, longUnquoted, quoteBoundary),
                0,
                true
        );

        List<String> params = ctx.snapshotEvents().get(0).parameters();
        assertThat(params.get(0)).startsWith("'").endsWith("...'");
        assertThat(params.get(1)).doesNotStartWith("'").endsWith("...").doesNotEndWith("'");
        assertThat(params.get(2)).startsWith("'").endsWith("...'").doesNotContain("'''...");
    }

    @Test
    void enforcesMaxQueriesCapTracksTotalExecutedAndReturnsDetachedCounter() {
        StudioTraceContext ctx = new StudioTraceContext("cap-test", 2);
        AtomicLong c1 = ctx.recordSql("SELECT 1", 100_000L, Map.of(), 0, true, 0L, null, List.of(), false, false, null);
        ctx.recordSql("SELECT 2", 100_000L, Map.of(), 0, true, 0L, null, List.of(), false, false, null);
        AtomicLong c3 = ctx.recordSql("SELECT 3", 100_000L, Map.of(), 0, true, 5L, null, List.of(), false, false, null);
        c1.incrementAndGet();
        c3.incrementAndGet();

        assertThat(ctx.snapshotEvents()).hasSize(2);
        assertThat(ctx.snapshotEvents().get(0).rowCount()).isEqualTo(1L);
        assertThat(ctx.getTotalExecutedSqlCount()).isEqualTo(3);
        assertThat(ctx.isSqlTruncated()).isTrue();
        assertThat(c3.get()).isEqualTo(6L);
    }

    @Test
    void tracksConnectionWaitCommitsRollbacksAndClearEventsResetsAllState() {
        StudioTraceContext ctx = new StudioTraceContext("counters");
        ctx.recordSql("SELECT 1", 1_000_000L);
        ctx.recordConnectionWait(2_500_000L);
        ctx.recordConnectionWait(1_500_000L);
        ctx.recordCommit();
        ctx.recordRollback();

        assertThat(ctx.getConnectionAcquisitions()).isEqualTo(2);
        assertThat(ctx.getTotalConnectionWaitMs()).isEqualTo(4.0);
        assertThat(ctx.getTransactionCommits()).isEqualTo(1);
        assertThat(ctx.getTransactionRollbacks()).isEqualTo(1);

        ctx.clearEvents();
        assertThat(ctx.snapshotEvents()).isEmpty();
        assertThat(ctx.getTotalExecutedSqlCount()).isZero();
        assertThat(ctx.isSqlTruncated()).isFalse();
        assertThat(ctx.getConnectionAcquisitions()).isZero();
        assertThat(ctx.getTotalConnectionWaitMs()).isZero();
        assertThat(ctx.getTransactionCommits()).isZero();
        assertThat(ctx.getTransactionRollbacks()).isZero();
    }
}
