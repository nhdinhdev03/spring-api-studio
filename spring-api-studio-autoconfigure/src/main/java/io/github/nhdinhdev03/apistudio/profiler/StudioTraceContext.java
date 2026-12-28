package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Per-request mutable trace context holding captured SQL events and bound parameter previews.
 */
public final class StudioTraceContext {

    private static final int MAX_QUERIES_PER_REQUEST = 500;
    private static final int MAX_PARAM_VALUE_LENGTH = 80;
    private static final Pattern SENSITIVE_COLUMN_HINT = Pattern.compile(
            "(?i)(password|passwd|secret|token|api_?key|authorization|credit_?card)\\s*=\\s*\\?"
    );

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

    public void recordSql(String rawSql, long durationNanos) {
        recordSql(rawSql, durationNanos, List.of(), 0, false);
    }

    public synchronized void recordSql(
            String rawSql,
            long durationNanos,
            List<String> rawParams,
            int batchSize,
            boolean maskSensitive
    ) {
        if (rawSql == null || rawSql.isBlank() || events.size() >= MAX_QUERIES_PER_REQUEST) {
            return;
        }
        String displaySql = SqlNormalizer.cleanDisplay(rawSql);
        String normalized = SqlNormalizer.normalize(rawSql);
        String operation = SqlNormalizer.extractOperation(displaySql);
        String table = SqlNormalizer.extractTableName(displaySql, operation);
        double durationMs = durationNanos / 1_000_000.0;

        List<String> safeParams = sanitizeParams(displaySql, rawParams, maskSensitive);
        String renderedSql = inlineParameters(displaySql, safeParams);

        events.add(new SqlQueryEvent(
                events.size() + 1,
                displaySql,
                renderedSql,
                safeParams,
                normalized,
                operation,
                table,
                durationMs,
                Math.max(0, batchSize),
                false,
                false
        ));
    }

    public synchronized List<SqlQueryEvent> snapshotEvents() {
        return List.copyOf(events);
    }

    private List<String> sanitizeParams(String sql, List<String> rawParams, boolean maskSensitive) {
        if (rawParams == null || rawParams.isEmpty()) {
            return List.of();
        }
        boolean hasSensitiveEq = maskSensitive && SENSITIVE_COLUMN_HINT.matcher(sql).find();
        List<String> result = new ArrayList<>(rawParams.size());
        int paramIdx = 0;
        for (String val : rawParams) {
            paramIdx++;
            if (val == null) {
                result.add("NULL");
                continue;
            }
            if (hasSensitiveEq && isSensitivePlaceholder(sql, paramIdx)) {
                result.add("'***REDACTED***'");
                continue;
            }
            if (val.length() > MAX_PARAM_VALUE_LENGTH) {
                result.add(val.substring(0, MAX_PARAM_VALUE_LENGTH) + "...'");
            } else {
                result.add(val);
            }
        }
        return List.copyOf(result);
    }

    private boolean isSensitivePlaceholder(String sql, int oneBasedParamIndex) {
        int seen = 0;
        int idx = 0;
        while ((idx = sql.indexOf('?', idx)) >= 0) {
            seen++;
            if (seen == oneBasedParamIndex) {
                int start = Math.max(0, idx - 32);
                String prefix = sql.substring(start, idx + 1);
                return SENSITIVE_COLUMN_HINT.matcher(prefix).find();
            }
            idx++;
        }
        return false;
    }

    static String inlineParameters(String sql, List<String> params) {
        if (params == null || params.isEmpty()) {
            return sql;
        }
        StringBuilder out = new StringBuilder(sql.length() + params.size() * 8);
        int paramIdx = 0;
        boolean inSingleQuote = false;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (c == '\'') {
                inSingleQuote = !inSingleQuote;
                out.append(c);
            } else if (c == '?' && !inSingleQuote && paramIdx < params.size()) {
                out.append(params.get(paramIdx++));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
