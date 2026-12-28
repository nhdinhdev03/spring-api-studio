package io.github.nhdinhdev03.apistudio.model;

/**
 * Summary finding raised when an identical rendered SELECT query executes multiple times in one request.
 */
public record DuplicateQueryFinding(
        String renderedSql,
        String tableName,
        int executionCount,
        double totalDurationMs,
        String origin,
        String suggestion
) {
}
