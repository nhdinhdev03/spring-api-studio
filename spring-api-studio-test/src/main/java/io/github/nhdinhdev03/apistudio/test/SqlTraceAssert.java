package io.github.nhdinhdev03.apistudio.test;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Standalone fluent assertion API for {@link ApiTraceRecord} instances with zero runtime dependency on AssertJ.
 */
public final class SqlTraceAssert {

    private final ApiTraceRecord actual;

    private SqlTraceAssert(ApiTraceRecord actual) {
        if (actual == null) {
            throw new AssertionError("Expected non-null ApiTraceRecord, but got null.");
        }
        this.actual = actual;
    }

    /**
     * Begins a fluent assertion chain for the given {@link ApiTraceRecord}.
     */
    public static SqlTraceAssert assertThat(ApiTraceRecord trace) {
        return new SqlTraceAssert(trace);
    }

    /**
     * Asserts that no N+1 SELECT query pattern was detected.
     */
    public SqlTraceAssert hasNoNPlusOne() {
        SqlAssertionFormatter.SqlConstraints c = new SqlAssertionFormatter.SqlConstraints(
                -1, -1, -1L,
                true, SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                false, SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                false
        );
        return checkConstraints(c);
    }

    /**
     * Asserts that no exact duplicate SELECT queries were detected.
     */
    public SqlTraceAssert hasNoDuplicateQueries() {
        SqlAssertionFormatter.SqlConstraints c = new SqlAssertionFormatter.SqlConstraints(
                -1, -1, -1L,
                false, SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                true, SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                false
        );
        return checkConstraints(c);
    }

    /**
     * Asserts that no SQL query was triggered by OSIV lazy-loading during serialization/view rendering.
     */
    public SqlTraceAssert hasNoOsiv() {
        SqlAssertionFormatter.SqlConstraints c = new SqlAssertionFormatter.SqlConstraints(
                -1, -1, -1L,
                false, SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                false, SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                true
        );
        return checkConstraints(c);
    }

    /**
     * Asserts that total executed SQL statements are less than or equal to {@code max}.
     */
    public SqlTraceAssert hasQueryCountAtMost(int max) {
        if (max < 0) {
            throw new IllegalArgumentException("max must be >= 0, got " + max);
        }
        SqlAssertionFormatter.SqlConstraints c = new SqlAssertionFormatter.SqlConstraints(
                max, -1, -1L,
                false, SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                false, SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                false
        );
        return checkConstraints(c);
    }

    /**
     * Asserts that executed {@code SELECT} statements are less than or equal to {@code max}.
     */
    public SqlTraceAssert hasSelectCountAtMost(int max) {
        if (max < 0) {
            throw new IllegalArgumentException("max must be >= 0, got " + max);
        }
        SqlAssertionFormatter.SqlConstraints c = new SqlAssertionFormatter.SqlConstraints(
                -1, max, -1L,
                false, SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                false, SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                false
        );
        return checkConstraints(c);
    }

    /**
     * Asserts that no individual SQL query reached or exceeded {@code slowThresholdMs} milliseconds.
     */
    public SqlTraceAssert hasNoSlowQueries(long slowThresholdMs) {
        if (slowThresholdMs < 0) {
            throw new IllegalArgumentException("slowThresholdMs must be >= 0, got " + slowThresholdMs);
        }
        List<SqlQueryEvent> slow = new ArrayList<>();
        for (SqlQueryEvent event : SqlAssertionFormatter.safeQueries(actual)) {
            if (SqlAssertionFormatter.round2(event.durationMs()) >= slowThresholdMs) {
                slow.add(event);
            }
        }
        if (!slow.isEmpty()) {
            slow.sort(Comparator.comparingDouble(SqlQueryEvent::durationMs).reversed());
            StringBuilder sb = new StringBuilder(256);
            sb.append("SQL Regression Gate FAILED for ").append(traceSubject()).append('\n');
            sb.append(String.format(
                    Locale.ROOT,
                    "  Violation: Slow SQL queries detected (threshold = %d ms): expected 0, actual = %d%n",
                    slowThresholdMs, slow.size()
            ));
            SqlAssertionFormatter.appendQuerySection(sb, "Slow SQL queries", slow);
            throw new AssertionError(sb.toString().stripTrailing());
        }
        return this;
    }

    /**
     * Asserts that cumulative SQL execution time is less than or equal to {@code maxMs} milliseconds.
     */
    public SqlTraceAssert hasTotalSqlTimeAtMost(double maxMs) {
        if (maxMs < 0.0) {
            throw new IllegalArgumentException("maxMs must be >= 0, got " + maxMs);
        }
        if (actual.totalSqlMs() > maxMs) {
            List<SqlQueryEvent> byDuration = new ArrayList<>(SqlAssertionFormatter.safeQueries(actual));
            byDuration.sort(Comparator.comparingDouble(SqlQueryEvent::durationMs).reversed());
            StringBuilder sb = new StringBuilder(256);
            sb.append("SQL Regression Gate FAILED for ").append(traceSubject()).append('\n');
            sb.append(String.format(
                    Locale.ROOT,
                    "  Violation: Max SQL execution time exceeded: expected <= %.2f ms, actual = %.2f ms%n",
                    maxMs, actual.totalSqlMs()
            ));
            SqlAssertionFormatter.appendQuerySection(sb, "Slowest SQL queries", byDuration);
            throw new AssertionError(sb.toString().stripTrailing());
        }
        return this;
    }

    /**
     * Asserts that no SQL query in the trace ended in failure.
     */
    public SqlTraceAssert hasNoFailedQueries() {
        List<SqlQueryEvent> failed = new ArrayList<>();
        for (SqlQueryEvent event : SqlAssertionFormatter.safeQueries(actual)) {
            if (event.failed()) {
                failed.add(event);
            }
        }
        if (!failed.isEmpty()) {
            StringBuilder sb = new StringBuilder(256);
            sb.append("SQL Regression Gate FAILED for ").append(traceSubject()).append('\n');
            sb.append(String.format(
                    Locale.ROOT,
                    "  Violation: Failed SQL queries detected: expected 0, actual = %d%n",
                    failed.size()
            ));
            SqlAssertionFormatter.appendQuerySection(sb, "Failed SQL queries", failed);
            throw new AssertionError(sb.toString().stripTrailing());
        }
        return this;
    }

    private SqlTraceAssert checkConstraints(SqlAssertionFormatter.SqlConstraints constraints) {
        SqlAssertionFormatter.EvaluationResult eval = SqlAssertionFormatter.evaluate(actual, constraints);
        if (eval.hasViolations()) {
            throw new AssertionError(SqlAssertionFormatter.formatReport(traceSubject(), actual, eval));
        }
        return this;
    }

    private String traceSubject() {
        String method = SqlAssertionFormatter.safeText(actual.method(), "TRACE");
        String path = SqlAssertionFormatter.safeText(actual.path(), actual.traceId());
        return method + " " + path + " (traceId=" + SqlAssertionFormatter.safeText(actual.traceId(), "unknown") + ")";
    }
}
