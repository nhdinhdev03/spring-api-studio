package io.github.nhdinhdev03.apistudio.model;

/**
 * Captured SQL query event recorded inside an API trace.
 */
public record SqlQueryEvent(
        int index,
        String sql,
        String normalizedSql,
        String operation,
        String tableName,
        double durationMs,
        boolean slow,
        boolean nPlusOneSuspect
) {
}
