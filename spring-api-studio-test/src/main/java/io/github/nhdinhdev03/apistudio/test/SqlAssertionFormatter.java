package io.github.nhdinhdev03.apistudio.test;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.DuplicateQueryFinding;
import io.github.nhdinhdev03.apistudio.model.NPlusOneFinding;
import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Shared constraint evaluation and CI-friendly SQL failure report formatter.
 */
final class SqlAssertionFormatter {

    static final int DEFAULT_N_PLUS_ONE_THRESHOLD = 3;
    static final int DEFAULT_DUPLICATE_THRESHOLD = 2;
    static final long DEFAULT_SLOW_QUERY_MS = 100L;

    private static final int MAX_LISTED_QUERIES = 25;
    private static final int MAX_SAMPLES_PER_FINDING = 3;
    private static final int MAX_SQL_LENGTH = 260;

    record SqlConstraints(
            int maxQueries,
            int maxSelects,
            long maxSqlTimeMs,
            boolean checkNPlusOne,
            int nPlusOneThreshold,
            boolean checkDuplicates,
            int duplicateThreshold,
            boolean checkOsiv
    ) {
        boolean hasAnyConstraint() {
            return maxQueries >= 0
                    || maxSelects >= 0
                    || maxSqlTimeMs >= 0
                    || checkNPlusOne
                    || checkDuplicates
                    || checkOsiv;
        }
    }

    record EvaluationResult(List<String> violations, boolean nPlusOneViolated, boolean duplicateViolated,
                            boolean osivViolated, boolean maxQueriesViolated, boolean maxSelectsViolated,
                            boolean maxTimeViolated) {
        boolean hasViolations() {
            return !violations.isEmpty();
        }
    }

    private SqlAssertionFormatter() {
    }

    static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    static int effectiveQueryCount(ApiTraceRecord trace) {
        return Math.max(trace.sqlCount(), trace.totalExecutedSqlCount());
    }

    static List<SqlQueryEvent> safeQueries(ApiTraceRecord trace) {
        return trace.sqlQueries() == null ? List.of() : trace.sqlQueries();
    }

    static List<NPlusOneFinding> safeNPlusOneFindings(ApiTraceRecord trace) {
        return trace.nPlusOneFindings() == null ? List.of() : trace.nPlusOneFindings();
    }

    static List<DuplicateQueryFinding> safeDuplicateFindings(ApiTraceRecord trace) {
        return trace.duplicateFindings() == null ? List.of() : trace.duplicateFindings();
    }

    static List<NPlusOneFinding> findingsByCategory(ApiTraceRecord trace, String category) {
        List<NPlusOneFinding> matches = new ArrayList<>();
        for (NPlusOneFinding finding : safeNPlusOneFindings(trace)) {
            if (category.equals(finding.category())) {
                matches.add(finding);
            }
        }
        return matches;
    }

    static List<SqlQueryEvent> selectQueries(ApiTraceRecord trace) {
        List<SqlQueryEvent> selects = new ArrayList<>();
        for (SqlQueryEvent event : safeQueries(trace)) {
            if ("SELECT".equalsIgnoreCase(event.operation())) {
                selects.add(event);
            }
        }
        return selects;
    }

    static List<SqlQueryEvent> osivQueries(ApiTraceRecord trace) {
        List<SqlQueryEvent> osiv = new ArrayList<>();
        for (SqlQueryEvent event : safeQueries(trace)) {
            if (event.osivTriggered()) {
                osiv.add(event);
            }
        }
        return osiv;
    }

    static EvaluationResult evaluate(ApiTraceRecord trace, SqlConstraints c) {
        List<String> violations = new ArrayList<>();
        boolean maxQueriesViolated = false;
        boolean maxSelectsViolated = false;
        boolean maxTimeViolated = false;
        boolean nPlusOneViolated = false;
        boolean duplicateViolated = false;
        boolean osivViolated = false;

        int totalQueries = effectiveQueryCount(trace);
        if (c.maxQueries() >= 0 && totalQueries > c.maxQueries()) {
            maxQueriesViolated = true;
            String truncatedNote = trace.sqlTruncated()
                    ? String.format(Locale.ROOT, " (captured %d, truncated)", trace.sqlCount())
                    : "";
            violations.add(String.format(
                    Locale.ROOT,
                    "Max SQL queries exceeded: expected <= %d, actual = %d%s",
                    c.maxQueries(), totalQueries, truncatedNote
            ));
        }

        if (c.maxSelects() >= 0) {
            int selectCount = selectQueries(trace).size();
            if (selectCount > c.maxSelects()) {
                maxSelectsViolated = true;
                String truncatedNote = trace.sqlTruncated()
                        ? " (counted from captured queries; trace truncated)"
                        : "";
                violations.add(String.format(
                        Locale.ROOT,
                        "Max SELECT queries exceeded: expected <= %d, actual = %d%s",
                        c.maxSelects(), selectCount, truncatedNote
                ));
            }
        }

        if (c.maxSqlTimeMs() >= 0 && trace.totalSqlMs() > c.maxSqlTimeMs()) {
            maxTimeViolated = true;
            violations.add(String.format(
                    Locale.ROOT,
                    "Max SQL execution time exceeded: expected <= %d ms, actual = %.2f ms",
                    c.maxSqlTimeMs(), trace.totalSqlMs()
            ));
        }

        if (c.checkNPlusOne()) {
            List<NPlusOneFinding> nPlusOneFindings = findingsByCategory(trace, "N_PLUS_ONE");
            if (trace.nPlusOneDetected() || !nPlusOneFindings.isEmpty()) {
                nPlusOneViolated = true;
                violations.add(String.format(
                        Locale.ROOT,
                        "N+1 query pattern detected (threshold = %d): expected 0 patterns, actual = %d",
                        c.nPlusOneThreshold(), Math.max(1, nPlusOneFindings.size())
                ));
            }
        }

        if (c.checkDuplicates()) {
            List<DuplicateQueryFinding> duplicates = safeDuplicateFindings(trace);
            if (trace.duplicateQueryCount() > 0 || !duplicates.isEmpty()) {
                duplicateViolated = true;
                violations.add(String.format(
                        Locale.ROOT,
                        "Duplicate SELECT queries detected (threshold = %d): expected 0 redundant executions, actual = %d (across %d pattern%s)",
                        c.duplicateThreshold(),
                        trace.duplicateQueryCount(),
                        duplicates.size(),
                        duplicates.size() == 1 ? "" : "s"
                ));
            }
        }

        if (c.checkOsiv()) {
            List<SqlQueryEvent> osivEvents = osivQueries(trace);
            List<NPlusOneFinding> osivFindings = findingsByCategory(trace, "OSIV_LAZY_LOAD");
            int actualOsiv = Math.max(trace.osivQueryCount(), osivEvents.size());
            if (actualOsiv > 0 || !osivFindings.isEmpty()) {
                osivViolated = true;
                violations.add(String.format(
                        Locale.ROOT,
                        "OSIV lazy-load queries detected: expected 0, actual = %d",
                        Math.max(actualOsiv, osivFindings.size())
                ));
            }
        }

        return new EvaluationResult(
                violations,
                nPlusOneViolated,
                duplicateViolated,
                osivViolated,
                maxQueriesViolated,
                maxSelectsViolated,
                maxTimeViolated
        );
    }

    static String formatReport(String subject, ApiTraceRecord trace, EvaluationResult eval) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("SQL Regression Gate FAILED for ").append(subject).append('\n');
        sb.append("  Summary: ")
                .append(effectiveQueryCount(trace)).append(" SQL (")
                .append(selectQueries(trace).size()).append(" SELECT), ")
                .append(String.format(Locale.ROOT, "%.2f ms", trace.totalSqlMs()));
        if (trace.sqlTruncated()) {
            sb.append(" [truncated: ").append(trace.sqlCount()).append('/').append(trace.totalExecutedSqlCount()).append(']');
        }
        if (trace.connectionAcquisitions() > 0 || trace.transactionCommits() > 0 || trace.transactionRollbacks() > 0) {
            sb.append(" | conn=")
                    .append(trace.connectionAcquisitions())
                    .append(String.format(Locale.ROOT, " (wait %.2f ms)", trace.totalConnectionWaitMs()))
                    .append(" | tx=")
                    .append(trace.transactionCommits()).append(" commit, ")
                    .append(trace.transactionRollbacks()).append(" rollback");
        }
        sb.append('\n');

        sb.append("  Violations (").append(eval.violations().size()).append("):\n");
        for (String violation : eval.violations()) {
            sb.append("    - ").append(violation).append('\n');
        }

        if (eval.nPlusOneViolated()) {
            appendNPlusOneSection(sb, trace);
        }
        if (eval.duplicateViolated()) {
            appendDuplicateSection(sb, trace);
        }
        if (eval.osivViolated()) {
            appendOsivSection(sb, trace);
        }
        if (eval.maxTimeViolated()) {
            List<SqlQueryEvent> byDuration = new ArrayList<>(safeQueries(trace));
            byDuration.sort(Comparator.comparingDouble(SqlQueryEvent::durationMs).reversed());
            appendQuerySection(sb, "Slowest SQL queries", byDuration);
        } else if (eval.maxQueriesViolated()) {
            appendQuerySection(sb, "Executed SQL queries", safeQueries(trace));
        } else if (eval.maxSelectsViolated()) {
            appendQuerySection(sb, "Executed SELECT queries", selectQueries(trace));
        }

        return sb.toString().stripTrailing();
    }

    static void appendNPlusOneSection(StringBuilder sb, ApiTraceRecord trace) {
        List<NPlusOneFinding> findings = findingsByCategory(trace, "N_PLUS_ONE");
        List<SqlQueryEvent> queries = safeQueries(trace);
        sb.append("  N+1 Findings:\n");
        if (findings.isEmpty()) {
            sb.append("    (flagged by trace.nPlusOneDetected() without finding details)\n");
            return;
        }
        for (NPlusOneFinding finding : findings) {
            sb.append(String.format(
                    Locale.ROOT,
                    "    * [%dx | %.2f ms | table=%s | origin=%s] %s%n",
                    finding.executionCount(),
                    finding.totalDurationMs(),
                    safeText(finding.tableName(), "unknown"),
                    safeText(finding.origin(), "unknown"),
                    truncateSql(safeText(finding.normalizedSql(), "<unknown sql>"))
            ));
            if (finding.suggestion() != null && !finding.suggestion().isBlank()) {
                sb.append("      Hint: ").append(finding.suggestion()).append('\n');
            }
            int shown = 0;
            for (SqlQueryEvent event : queries) {
                if (finding.normalizedSql() != null && finding.normalizedSql().equals(event.normalizedSql())) {
                    appendQueryBullet(sb, "      ", event);
                    shown++;
                    if (shown >= MAX_SAMPLES_PER_FINDING) {
                        break;
                    }
                }
            }
        }
    }

    static void appendDuplicateSection(StringBuilder sb, ApiTraceRecord trace) {
        List<DuplicateQueryFinding> findings = safeDuplicateFindings(trace);
        sb.append("  Duplicate Query Findings:\n");
        if (findings.isEmpty()) {
            sb.append("    (flagged by trace.duplicateQueryCount()=").append(trace.duplicateQueryCount()).append(" without finding details)\n");
            return;
        }
        for (DuplicateQueryFinding finding : findings) {
            sb.append(String.format(
                    Locale.ROOT,
                    "    * [%dx | %.2f ms | table=%s | origin=%s] %s%n",
                    finding.executionCount(),
                    finding.totalDurationMs(),
                    safeText(finding.tableName(), "unknown"),
                    safeText(finding.origin(), "unknown"),
                    truncateSql(safeText(finding.renderedSql(), "<unknown sql>"))
            ));
            if (finding.suggestion() != null && !finding.suggestion().isBlank()) {
                sb.append("      Hint: ").append(finding.suggestion()).append('\n');
            }
        }
    }

    static void appendOsivSection(StringBuilder sb, ApiTraceRecord trace) {
        List<NPlusOneFinding> osivFindings = findingsByCategory(trace, "OSIV_LAZY_LOAD");
        List<SqlQueryEvent> osivEvents = osivQueries(trace);
        sb.append("  OSIV Lazy-Load Queries:\n");
        for (NPlusOneFinding finding : osivFindings) {
            sb.append(String.format(
                    Locale.ROOT,
                    "    * [%dx | %.2f ms | table=%s | origin=%s] %s%n",
                    finding.executionCount(),
                    finding.totalDurationMs(),
                    safeText(finding.tableName(), "unknown"),
                    safeText(finding.origin(), "unknown"),
                    truncateSql(safeText(finding.normalizedSql(), "<unknown sql>"))
            ));
            if (finding.suggestion() != null && !finding.suggestion().isBlank()) {
                sb.append("      Hint: ").append(finding.suggestion()).append('\n');
            }
        }
        int limit = Math.min(osivEvents.size(), MAX_LISTED_QUERIES);
        for (int i = 0; i < limit; i++) {
            appendQueryBullet(sb, "      ", osivEvents.get(i));
        }
        if (osivEvents.size() > limit) {
            sb.append("      ... and ").append(osivEvents.size() - limit).append(" more OSIV queries\n");
        }
    }

    static void appendQuerySection(StringBuilder sb, String title, List<SqlQueryEvent> queries) {
        sb.append("  ").append(title).append(" (").append(queries.size()).append("):\n");
        int limit = Math.min(queries.size(), MAX_LISTED_QUERIES);
        for (int i = 0; i < limit; i++) {
            appendQueryBullet(sb, "    ", queries.get(i));
        }
        if (queries.size() > limit) {
            sb.append("    ... and ").append(queries.size() - limit).append(" more queries\n");
        }
    }

    static void appendQueryBullet(StringBuilder sb, String indent, SqlQueryEvent event) {
        sb.append(indent)
                .append('#').append(event.index())
                .append(" [").append(String.format(Locale.ROOT, "%.2f ms", event.durationMs()))
                .append(" | table=").append(safeText(event.tableName(), "unknown"))
                .append(" | origin=").append(safeText(event.origin(), "unknown"));
        if (event.osivTriggered()) {
            sb.append(" | OSIV");
        }
        if (event.failed()) {
            sb.append(" | FAILED");
        }
        sb.append("] ").append(truncateSql(displaySql(event))).append('\n');
        if (event.failed() && event.errorMessage() != null && !event.errorMessage().isBlank()) {
            sb.append(indent).append("  Error: ").append(event.errorMessage()).append('\n');
        }
    }

    static String displaySql(SqlQueryEvent event) {
        if (event.renderedSql() != null && !event.renderedSql().isBlank()) {
            return event.renderedSql();
        }
        if (event.sql() != null && !event.sql().isBlank()) {
            return event.sql();
        }
        return safeText(event.normalizedSql(), "<unknown sql>");
    }

    static String safeText(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value;
    }

    private static String truncateSql(String sql) {
        String singleLine = sql.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s+", " ").trim();
        if (singleLine.length() <= MAX_SQL_LENGTH) {
            return singleLine;
        }
        return singleLine.substring(0, MAX_SQL_LENGTH - 3) + "...";
    }
}
