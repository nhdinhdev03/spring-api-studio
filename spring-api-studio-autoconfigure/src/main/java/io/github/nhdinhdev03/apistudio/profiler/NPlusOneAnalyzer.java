package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.DuplicateQueryFinding;
import io.github.nhdinhdev03.apistudio.model.NPlusOneFinding;
import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Analyzes per-request SQL statements to flag slow queries, N+1 SELECT patterns,
 * exact duplicate SELECT queries, unbatched DML loops, and OSIV lazy-loading.
 */
public final class NPlusOneAnalyzer {

    public record AnalysisResult(
            List<SqlQueryEvent> queries,
            List<NPlusOneFinding> findings,
            List<DuplicateQueryFinding> duplicateFindings,
            double totalSqlMs,
            int slowQueryCount,
            boolean nPlusOneDetected,
            int duplicateQueryCount,
            int osivQueryCount
    ) {
    }

    private NPlusOneAnalyzer() {
    }

    public static AnalysisResult analyze(List<SqlQueryEvent> rawEvents, int nPlusOneThreshold, long slowQueryMs) {
        return analyze(rawEvents, nPlusOneThreshold, 2, slowQueryMs);
    }

    public static AnalysisResult analyze(
            List<SqlQueryEvent> rawEvents,
            int nPlusOneThreshold,
            int duplicateQueryThreshold,
            long slowQueryMs
    ) {
        int nPlusOneLimit = Math.max(2, nPlusOneThreshold);
        int duplicateLimit = Math.max(2, duplicateQueryThreshold);
        long slowLimit = Math.max(1L, slowQueryMs);

        Map<String, List<SqlQueryEvent>> selectByNormalized = new LinkedHashMap<>();
        Map<String, List<SqlQueryEvent>> selectByRendered = new LinkedHashMap<>();
        Map<String, List<SqlQueryEvent>> unbatchedDmlByNormalized = new LinkedHashMap<>();
        Map<String, List<SqlQueryEvent>> osivByNormalized = new LinkedHashMap<>();

        double totalSqlMs = 0.0;
        int slowCount = 0;
        int osivCount = 0;

        for (SqlQueryEvent event : rawEvents) {
            double roundedDuration = round2(event.durationMs());
            totalSqlMs += event.durationMs();
            if (roundedDuration >= slowLimit) {
                slowCount++;
            }

            if (event.osivTriggered()) {
                osivCount++;
                String osivKey = (event.normalizedSql() != null && !event.normalizedSql().isBlank())
                        ? event.normalizedSql()
                        : canonicalRendered(event);
                osivByNormalized.computeIfAbsent(osivKey, k -> new ArrayList<>()).add(event);
            }

            if ("SELECT".equals(event.operation())) {
                if (event.normalizedSql() != null && !event.normalizedSql().isBlank()) {
                    selectByNormalized.computeIfAbsent(event.normalizedSql(), k -> new ArrayList<>()).add(event);
                }
                String renderedKey = canonicalRendered(event);
                if (!renderedKey.isBlank()) {
                    selectByRendered.computeIfAbsent(renderedKey, k -> new ArrayList<>()).add(event);
                }
            } else if (isDml(event.operation())
                    && event.batchSize() == 0
                    && event.normalizedSql() != null
                    && !event.normalizedSql().isBlank()) {
                unbatchedDmlByNormalized.computeIfAbsent(event.normalizedSql(), k -> new ArrayList<>()).add(event);
            }
        }

        Set<String> duplicateRenderedKeys = new LinkedHashSet<>();
        List<DuplicateQueryFinding> duplicateFindings = new ArrayList<>();
        int duplicateQueryCount = 0;

        for (Map.Entry<String, List<SqlQueryEvent>> entry : selectByRendered.entrySet()) {
            List<SqlQueryEvent> group = entry.getValue();
            if (group.size() >= duplicateLimit) {
                String renderedKey = entry.getKey();
                duplicateRenderedKeys.add(renderedKey);
                duplicateQueryCount += group.size() - 1;
                String table = group.get(0).tableName();
                double groupDuration = round2(sumDurations(group));
                String origin = firstOrigin(group);
                String suggestion = String.format(
                        "Executed identical SELECT query %d times on '%s'. Consider caching, memoizing, or reusing the loaded result within the request.",
                        group.size(), table
                );
                duplicateFindings.add(new DuplicateQueryFinding(
                        renderedKey, table, group.size(), groupDuration, origin, suggestion
                ));
            }
        }

        Set<String> suspectNPlusOneNormalized = new LinkedHashSet<>();
        List<NPlusOneFinding> findings = new ArrayList<>();

        for (Map.Entry<String, List<SqlQueryEvent>> entry : selectByNormalized.entrySet()) {
            List<SqlQueryEvent> group = entry.getValue();
            if (group.size() < nPlusOneLimit) {
                continue;
            }
            Set<String> distinctRendered = new LinkedHashSet<>();
            for (SqlQueryEvent event : group) {
                distinctRendered.add(canonicalRendered(event));
            }
            // Purely identical repeated SELECTs belong in DuplicateQueryFinding rather than N+1 JOIN FETCH advice.
            if (distinctRendered.size() < 2) {
                continue;
            }
            String normalized = entry.getKey();
            suspectNPlusOneNormalized.add(normalized);
            String table = group.get(0).tableName();
            double groupDuration = round2(sumDurations(group));
            String origin = firstOrigin(group);
            String suggestion = String.format(
                    "Detected %d repeated SELECT queries (%d distinct parameter sets) on '%s'. Consider JOIN FETCH, @EntityGraph, or @BatchSize.",
                    group.size(), distinctRendered.size(), table
            );
            findings.add(new NPlusOneFinding(
                    normalized, table, group.size(), groupDuration, suggestion, origin, "N_PLUS_ONE"
            ));
        }

        for (Map.Entry<String, List<SqlQueryEvent>> entry : unbatchedDmlByNormalized.entrySet()) {
            List<SqlQueryEvent> group = entry.getValue();
            if (group.size() < nPlusOneLimit) {
                continue;
            }
            String normalized = entry.getKey();
            String op = group.get(0).operation();
            String table = group.get(0).tableName();
            double groupDuration = round2(sumDurations(group));
            String origin = firstOrigin(group);
            String suggestion = String.format(
                    "Detected %d unbatched %s statements on '%s'. Enable hibernate.jdbc.batch_size or use JDBC addBatch()/executeBatch().",
                    group.size(), op, table
            );
            findings.add(new NPlusOneFinding(
                    normalized, table, group.size(), groupDuration, suggestion, origin, "UNBATCHED_DML"
            ));
        }

        for (Map.Entry<String, List<SqlQueryEvent>> entry : osivByNormalized.entrySet()) {
            List<SqlQueryEvent> group = entry.getValue();
            String normalized = entry.getKey();
            String table = group.get(0).tableName();
            double groupDuration = round2(sumDurations(group));
            String origin = firstOrigin(group);
            String suggestion = String.format(
                    "Triggered %d lazy-loaded SQL %s on '%s' during JSON/view serialization (OSIV). Fetch required associations before leaving the service layer.",
                    group.size(), group.size() == 1 ? "query" : "queries", table
            );
            findings.add(new NPlusOneFinding(
                    normalized, table, group.size(), groupDuration, suggestion, origin, "OSIV_LAZY_LOAD"
            ));
        }

        List<SqlQueryEvent> enriched = new ArrayList<>(rawEvents.size());
        for (SqlQueryEvent event : rawEvents) {
            double roundedDuration = round2(event.durationMs());
            boolean isSlow = roundedDuration >= slowLimit;
            boolean isNPlusOne = "SELECT".equals(event.operation())
                    && suspectNPlusOneNormalized.contains(event.normalizedSql());
            boolean isDuplicate = "SELECT".equals(event.operation())
                    && duplicateRenderedKeys.contains(canonicalRendered(event));
            List<String> frames = event.stackFrames() == null ? List.of() : List.copyOf(event.stackFrames());

            enriched.add(new SqlQueryEvent(
                    event.index(),
                    event.sql(),
                    event.renderedSql(),
                    event.parameters(),
                    event.normalizedSql(),
                    event.operation(),
                    event.tableName(),
                    roundedDuration,
                    event.batchSize(),
                    isSlow,
                    isNPlusOne,
                    isDuplicate,
                    event.rowCount(),
                    event.origin(),
                    frames,
                    event.osivTriggered(),
                    event.failed(),
                    event.errorMessage()
            ));
        }

        boolean nPlusOneDetected = !suspectNPlusOneNormalized.isEmpty();
        return new AnalysisResult(
                List.copyOf(enriched),
                List.copyOf(findings),
                List.copyOf(duplicateFindings),
                round2(totalSqlMs),
                slowCount,
                nPlusOneDetected,
                duplicateQueryCount,
                osivCount
        );
    }

    static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static boolean isDml(String operation) {
        return "INSERT".equals(operation) || "UPDATE".equals(operation) || "DELETE".equals(operation);
    }

    private static String canonicalRendered(SqlQueryEvent event) {
        String candidate = (event.renderedSql() != null && !event.renderedSql().isBlank())
                ? event.renderedSql()
                : event.sql();
        return SqlNormalizer.cleanDisplay(candidate);
    }

    private static double sumDurations(List<SqlQueryEvent> events) {
        double sum = 0.0;
        for (SqlQueryEvent event : events) {
            sum += event.durationMs();
        }
        return sum;
    }

    private static String firstOrigin(List<SqlQueryEvent> events) {
        for (SqlQueryEvent event : events) {
            if (event.origin() != null && !event.origin().isBlank()) {
                return event.origin();
            }
        }
        return null;
    }
}
