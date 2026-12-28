package io.github.nhdinhdev03.apistudio.model;

import java.util.List;

/**
 * Full HTTP + SQL profiling record captured for a single request.
 */
public record ApiTraceRecord(
        String traceId,
        String method,
        String path,
        String queryString,
        int status,
        double durationMs,
        String startedAt,
        int sqlCount,
        double totalSqlMs,
        int slowQueryCount,
        boolean nPlusOneDetected,
        List<NPlusOneFinding> nPlusOneFindings,
        List<SqlQueryEvent> sqlQueries,
        int duplicateQueryCount,
        List<DuplicateQueryFinding> duplicateFindings,
        int totalExecutedSqlCount,
        boolean sqlTruncated,
        double totalConnectionWaitMs,
        int connectionAcquisitions,
        int transactionCommits,
        int transactionRollbacks,
        int osivQueryCount,
        boolean failed
) {
    /**
     * Backward-compatible constructor defaulting extended profiling summary fields.
     */
    public ApiTraceRecord(
            String traceId,
            String method,
            String path,
            String queryString,
            int status,
            double durationMs,
            String startedAt,
            int sqlCount,
            double totalSqlMs,
            int slowQueryCount,
            boolean nPlusOneDetected,
            List<NPlusOneFinding> nPlusOneFindings,
            List<SqlQueryEvent> sqlQueries
    ) {
        this(
                traceId,
                method,
                path,
                queryString,
                status,
                durationMs,
                startedAt,
                sqlCount,
                totalSqlMs,
                slowQueryCount,
                nPlusOneDetected,
                nPlusOneFindings,
                sqlQueries,
                0,
                List.of(),
                sqlCount,
                false,
                0.0,
                0,
                0,
                0,
                0,
                false
        );
    }
}
