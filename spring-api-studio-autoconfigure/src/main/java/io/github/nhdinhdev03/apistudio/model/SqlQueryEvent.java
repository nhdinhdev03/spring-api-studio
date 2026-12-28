package io.github.nhdinhdev03.apistudio.model;

import java.util.List;

/**
 * Captured SQL query event recorded inside an API trace.
 */
public record SqlQueryEvent(
        int index,
        String sql,
        String renderedSql,
        List<String> parameters,
        String normalizedSql,
        String operation,
        String tableName,
        double durationMs,
        int batchSize,
        boolean slow,
        boolean nPlusOneSuspect
) {
}
