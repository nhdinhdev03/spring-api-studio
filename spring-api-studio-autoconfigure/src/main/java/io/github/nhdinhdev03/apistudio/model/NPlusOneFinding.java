package io.github.nhdinhdev03.apistudio.model;

/**
 * Summary finding raised when a SQL pattern repeats past a configured threshold or triggers OSIV lazy-loading.
 */
public record NPlusOneFinding(
        String normalizedSql,
        String tableName,
        int executionCount,
        double totalDurationMs,
        String suggestion,
        String origin,
        String category
) {
    /**
     * Backward-compatible constructor defaulting origin to null and category to {@code N_PLUS_ONE}.
     */
    public NPlusOneFinding(
            String normalizedSql,
            String tableName,
            int executionCount,
            double totalDurationMs,
            String suggestion
    ) {
        this(normalizedSql, tableName, executionCount, totalDurationMs, suggestion, null, "N_PLUS_ONE");
    }
}
