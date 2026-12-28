package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.NPlusOneFinding;
import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Analyzes per-request SQL statements to flag slow queries and repeated N+1 SELECT patterns.
 */
public final class NPlusOneAnalyzer {

    public record AnalysisResult(
            List<SqlQueryEvent> queries,
            List<NPlusOneFinding> findings,
            double totalSqlMs,
            int slowQueryCount,
            boolean nPlusOneDetected
    ) {
    }

    private NPlusOneAnalyzer() {
    }

    public static AnalysisResult analyze(List<SqlQueryEvent> rawEvents, int nPlusOneThreshold, long slowQueryMs) {
        int threshold = Math.max(2, nPlusOneThreshold);
        long slowLimit = Math.max(1L, slowQueryMs);

        Map<String, List<SqlQueryEvent>> selectGroups = new LinkedHashMap<>();
        double totalSqlMs = 0.0;
        int slowCount = 0;

        for (SqlQueryEvent event : rawEvents) {
            totalSqlMs += event.durationMs();
            if (event.durationMs() >= slowLimit) {
                slowCount++;
            }
            if ("SELECT".equals(event.operation()) && !event.normalizedSql().isBlank()) {
                selectGroups.computeIfAbsent(event.normalizedSql(), k -> new ArrayList<>()).add(event);
            }
        }

        Set<String> suspectNormalized = new LinkedHashSet<>();
        List<NPlusOneFinding> findings = new ArrayList<>();

        for (Map.Entry<String, List<SqlQueryEvent>> entry : selectGroups.entrySet()) {
            List<SqlQueryEvent> group = entry.getValue();
            if (group.size() >= threshold) {
                String normalized = entry.getKey();
                suspectNormalized.add(normalized);
                String table = group.get(0).tableName();
                double groupDuration = round2(group.stream().mapToDouble(SqlQueryEvent::durationMs).sum());
                String suggestion = String.format(
                        "Detected %d repeated SELECT queries on '%s'. Consider JOIN FETCH, @EntityGraph, or @BatchSize.",
                        group.size(), table
                );
                findings.add(new NPlusOneFinding(normalized, table, group.size(), groupDuration, suggestion));
            }
        }

        List<SqlQueryEvent> enriched = new ArrayList<>(rawEvents.size());
        for (SqlQueryEvent event : rawEvents) {
            boolean isSlow = event.durationMs() >= slowLimit;
            boolean isSuspect = "SELECT".equals(event.operation())
                    && suspectNormalized.contains(event.normalizedSql());
            enriched.add(new SqlQueryEvent(
                    event.index(),
                    event.sql(),
                    event.renderedSql(),
                    event.parameters(),
                    event.normalizedSql(),
                    event.operation(),
                    event.tableName(),
                    round2(event.durationMs()),
                    event.batchSize(),
                    isSlow,
                    isSuspect
            ));
        }

        return new AnalysisResult(
                List.copyOf(enriched),
                List.copyOf(findings),
                round2(totalSqlMs),
                slowCount,
                !findings.isEmpty()
        );
    }

    static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
