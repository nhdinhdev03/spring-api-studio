package io.github.nhdinhdev03.apistudio.test;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.profiler.NPlusOneAnalyzer;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContext;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContextHolder;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Programmatic SQL profiling helper for capturing and analyzing SQL executed by arbitrary code blocks.
 */
public final class SqlProfilerSession {

    /**
     * Holds both the return value of a profiled supplier and its captured {@link ApiTraceRecord}.
     *
     * @param value returned value from the supplier
     * @param trace captured SQL trace record
     * @param <T>   value type
     */
    public record CaptureResult<T>(T value, ApiTraceRecord trace) {
    }

    private SqlProfilerSession() {
    }

    /**
     * Captures all SQL statements executed by {@code action} using default analysis thresholds
     * ({@code nPlusOneThreshold=3}, {@code duplicateThreshold=2}, {@code slowQueryMs=100}).
     */
    public static ApiTraceRecord capture(Runnable action) {
        return capture(
                action,
                SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                SqlAssertionFormatter.DEFAULT_SLOW_QUERY_MS
        );
    }

    /**
     * Captures all SQL statements executed by {@code action} using custom analysis thresholds.
     */
    public static ApiTraceRecord capture(
            Runnable action,
            int nPlusOneThreshold,
            int duplicateThreshold,
            long slowQueryMs
    ) {
        Objects.requireNonNull(action, "action must not be null");
        CaptureResult<Void> result = capture(() -> {
            action.run();
            return null;
        }, nPlusOneThreshold, duplicateThreshold, slowQueryMs);
        return result.trace();
    }

    /**
     * Captures all SQL statements executed by {@code action} and returns both its value and trace
     * using default analysis thresholds ({@code nPlusOneThreshold=3}, {@code duplicateThreshold=2},
     * {@code slowQueryMs=100}).
     */
    public static <T> CaptureResult<T> capture(Supplier<T> action) {
        return capture(
                action,
                SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                SqlAssertionFormatter.DEFAULT_SLOW_QUERY_MS
        );
    }

    /**
     * Captures all SQL statements executed by {@code action} and returns both its value and trace
     * using custom analysis thresholds.
     */
    public static <T> CaptureResult<T> capture(
            Supplier<T> action,
            int nPlusOneThreshold,
            int duplicateThreshold,
            long slowQueryMs
    ) {
        Objects.requireNonNull(action, "action must not be null");
        String traceId = "session-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        StudioTraceContext current = new StudioTraceContext(traceId);
        StudioTraceContext previous = StudioTraceContextHolder.swap(current);
        try {
            T value = action.get();
            ApiTraceRecord trace = buildTraceRecord(
                    traceId,
                    "SESSION",
                    "SqlProfilerSession.capture",
                    current,
                    nPlusOneThreshold,
                    duplicateThreshold,
                    slowQueryMs
            );
            return new CaptureResult<>(value, trace);
        } finally {
            StudioTraceContextHolder.swap(previous);
        }
    }

    /**
     * Clears captured SQL events, counters, and truncation state on the currently active
     * {@link StudioTraceContext}, allowing tests to separate Arrange setup from Act assertions.
     */
    public static void reset() {
        StudioTraceContext current = StudioTraceContextHolder.get();
        if (current != null) {
            current.clearEvents();
        }
    }

    static ApiTraceRecord buildTraceRecord(
            String traceId,
            String method,
            String path,
            StudioTraceContext context,
            int nPlusOneThreshold,
            int duplicateThreshold,
            long slowQueryMs
    ) {
        double durationMs = SqlAssertionFormatter.round2((System.nanoTime() - context.getStartNanos()) / 1_000_000.0);
        NPlusOneAnalyzer.AnalysisResult analysis = NPlusOneAnalyzer.analyze(
                context.snapshotEvents(),
                nPlusOneThreshold,
                duplicateThreshold,
                slowQueryMs
        );
        return new ApiTraceRecord(
                traceId,
                method,
                path,
                null,
                0,
                durationMs,
                context.getStartedAt().toString(),
                analysis.queries().size(),
                analysis.totalSqlMs(),
                analysis.slowQueryCount(),
                analysis.nPlusOneDetected(),
                analysis.findings(),
                analysis.queries(),
                analysis.duplicateQueryCount(),
                analysis.duplicateFindings(),
                context.getTotalExecutedSqlCount(),
                context.isSqlTruncated(),
                SqlAssertionFormatter.round2(context.getTotalConnectionWaitMs()),
                context.getConnectionAcquisitions(),
                context.getTransactionCommits(),
                context.getTransactionRollbacks(),
                analysis.osivQueryCount(),
                false
        );
    }
}
