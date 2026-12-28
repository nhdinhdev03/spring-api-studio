package io.github.nhdinhdev03.apistudio.model;

/**
 * Summary finding raised when a normalized SELECT statement repeats past the N+1 threshold.
 */
public record NPlusOneFinding(
        String normalizedSql,
        String tableName,
        int executionCount,
        double totalDurationMs,
        String suggestion
) {
}
