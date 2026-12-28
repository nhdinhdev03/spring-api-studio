package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Per-request mutable trace context holding captured SQL events.
 */
public final class StudioTraceContext {

    private static final int MAX_QUERIES_PER_REQUEST = 500;

    private final String traceId;
    private final long startNanos;
    private final Instant startedAt;
    private final List<SqlQueryEvent> events = new ArrayList<>();

    public StudioTraceContext(String traceId) {
        this.traceId = traceId;
        this.startNanos = System.nanoTime();
        this.startedAt = Instant.now();
    }

    public String getTraceId() {
        return traceId;
    }

    public long getStartNanos() {
        return startNanos;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public synchronized void recordSql(String rawSql, long durationNanos) {
        if (rawSql == null || rawSql.isBlank() || events.size() >= MAX_QUERIES_PER_REQUEST) {
            return;
        }
        String displaySql = SqlNormalizer.cleanDisplay(rawSql);
        String normalized = SqlNormalizer.normalize(rawSql);
        String operation = SqlNormalizer.extractOperation(displaySql);
        String table = SqlNormalizer.extractTableName(displaySql, operation);
        double durationMs = durationNanos / 1_000_000.0;
        events.add(new SqlQueryEvent(
                events.size() + 1,
                displaySql,
                normalized,
                operation,
                table,
                durationMs,
                false,
                false
        ));
    }

    public synchronized List<SqlQueryEvent> snapshotEvents() {
        return List.copyOf(events);
    }
}
