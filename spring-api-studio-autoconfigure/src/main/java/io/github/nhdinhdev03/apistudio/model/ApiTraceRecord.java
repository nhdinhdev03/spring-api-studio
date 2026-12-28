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
        List<SqlQueryEvent> sqlQueries
) {
}
