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
        boolean nPlusOneSuspect,
        boolean duplicateExact,
        long rowCount,
        String origin,
        List<String> stackFrames,
        boolean osivTriggered,
        boolean failed,
        String errorMessage
) {
    /**
     * Backward-compatible constructor defaulting extended profiling metadata.
     */
    public SqlQueryEvent(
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
        this(
                index,
                sql,
                renderedSql,
                parameters,
                normalizedSql,
                operation,
                tableName,
                durationMs,
                batchSize,
                slow,
                nPlusOneSuspect,
                false,
                -1L,
                null,
                List.of(),
                false,
                false,
                null
        );
    }
}
