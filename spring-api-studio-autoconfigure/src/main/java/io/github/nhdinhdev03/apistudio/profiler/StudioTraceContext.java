package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;
import io.github.nhdinhdev03.apistudio.profiler.SqlNormalizer.Token;
import io.github.nhdinhdev03.apistudio.profiler.SqlNormalizer.TokenType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

/**
 * Per-request mutable trace context holding captured SQL events, lock-free row counters,
 * transaction/connection telemetry, and lexer-safe parameter masking/inlining.
 */
public final class StudioTraceContext {

    private static final int DEFAULT_MAX_QUERIES_PER_REQUEST = 500;
    private static final int MAX_PARAM_VALUE_LENGTH = 80;
    private static final String REDACTED_VALUE = "'***REDACTED***'";

    private static final Pattern CAMEL_BOUNDARY = Pattern.compile("([a-z0-9])([A-Z])");
    private static final Pattern SENSITIVE_COLUMN_TOKEN = Pattern.compile(
            "(^|_)(pwd|cvv|ssn|pin)(_|$)|(password|passwd|secret|token|api_?key|apikey|authorization|credentials?|private_?key|credit_?card|card_?number)"
    );
    private static final Pattern JWT_VALUE_PATTERN = Pattern.compile(
            "^eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]*"
    );
    private static final Pattern BCRYPT_VALUE_PATTERN = Pattern.compile("^\\$2[aby]\\$\\d{2}\\$.+");
    private static final Pattern ARGON2_VALUE_PATTERN = Pattern.compile("^\\$argon2[id]{0,2}\\$.+");
    private static final Pattern BEARER_VALUE_PATTERN = Pattern.compile("(?i)^bearer\\s+\\S{8,}");

    private static final Set<String> PREDICATE_KEYWORDS = Set.of("LIKE", "ILIKE");
    private static final Set<String> VALUE_WRAPPERS = Set.of("LOWER", "UPPER", "TRIM", "LTRIM", "RTRIM", "CAST", "COALESCE");

    private final ReentrantLock lock = new ReentrantLock();
    private final String traceId;
    private final int maxQueriesPerRequest;
    private final long startNanos;
    private final Instant startedAt;
    private final List<SqlEntry> entries = new ArrayList<>();

    private int totalExecutedSqlCount;
    private boolean sqlTruncated;
    private long totalConnectionWaitNanos;
    private int connectionAcquisitions;
    private int transactionCommits;
    private int transactionRollbacks;

    public StudioTraceContext(String traceId) {
        this(traceId, DEFAULT_MAX_QUERIES_PER_REQUEST);
    }

    public StudioTraceContext(String traceId, int maxQueriesPerRequest) {
        this.traceId = traceId;
        this.maxQueriesPerRequest = Math.max(1, maxQueriesPerRequest);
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
        recordSql(rawSql, durationNanos, Map.of(), 0, false, -1L, null, List.of(), false, false, null);
    }

    public void recordSql(
            String rawSql,
            long durationNanos,
            List<String> rawParams,
            int batchSize,
            boolean maskSensitive
    ) {
        Map<Integer, String> byIndex = toOneBasedMap(rawParams);
        recordSql(rawSql, durationNanos, byIndex, batchSize, maskSensitive, -1L, null, List.of(), false, false, null);
    }

    /**
     * Records a SQL execution using exact 1-based JDBC parameter indices and returns a mutable
     * {@link AtomicLong} row counter that callers (such as a {@code ResultSet} proxy) can increment lock-free.
     */
    public AtomicLong recordSql(
            String rawSql,
            long durationNanos,
            Map<Integer, String> boundParamsByIndex,
            int batchSize,
            boolean maskSensitive,
            long initialRowCount,
            String origin,
            List<String> stackFrames,
            boolean osivTriggered,
            boolean failed,
            String errorMessage
    ) {
        AtomicLong rowCount = new AtomicLong(initialRowCount);
        if (rawSql == null || rawSql.isBlank()) {
            return rowCount;
        }

        // Fast check under lock so queries past the cap avoid normalization/masking overhead.
        lock.lock();
        try {
            if (entries.size() >= maxQueriesPerRequest) {
                totalExecutedSqlCount++;
                sqlTruncated = true;
                return rowCount;
            }
        } finally {
            lock.unlock();
        }

        String displaySql = SqlNormalizer.cleanDisplay(rawSql);
        String normalized = SqlNormalizer.normalize(rawSql);
        String operation = SqlNormalizer.extractOperation(displaySql);
        String table = SqlNormalizer.extractTableName(displaySql, operation);
        double durationMs = durationNanos / 1_000_000.0;

        Map<Integer, String> safeParamsByIndex = sanitizeParams(displaySql, boundParamsByIndex, maskSensitive);
        List<String> safeParamsList = toOrderedList(safeParamsByIndex);
        String renderedSql = inlineParameters(displaySql, safeParamsByIndex);
        List<String> safeFrames = (stackFrames == null || stackFrames.isEmpty()) ? List.of() : List.copyOf(stackFrames);

        lock.lock();
        try {
            totalExecutedSqlCount++;
            if (entries.size() >= maxQueriesPerRequest) {
                sqlTruncated = true;
                return rowCount;
            }
            entries.add(new SqlEntry(
                    entries.size() + 1,
                    displaySql,
                    renderedSql,
                    safeParamsList,
                    normalized,
                    operation,
                    table,
                    durationMs,
                    Math.max(0, batchSize),
                    rowCount,
                    origin,
                    safeFrames,
                    osivTriggered,
                    failed,
                    errorMessage
            ));
        } finally {
            lock.unlock();
        }
        return rowCount;
    }

    public void recordConnectionWait(long waitNanos) {
        lock.lock();
        try {
            connectionAcquisitions++;
            totalConnectionWaitNanos += Math.max(0L, waitNanos);
        } finally {
            lock.unlock();
        }
    }

    public void recordCommit() {
        lock.lock();
        try {
            transactionCommits++;
        } finally {
            lock.unlock();
        }
    }

    public void recordRollback() {
        lock.lock();
        try {
            transactionRollbacks++;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Clears captured SQL events, counters, and truncation state (used by test session resets).
     */
    public void clearEvents() {
        lock.lock();
        try {
            entries.clear();
            totalExecutedSqlCount = 0;
            sqlTruncated = false;
            totalConnectionWaitNanos = 0L;
            connectionAcquisitions = 0;
            transactionCommits = 0;
            transactionRollbacks = 0;
        } finally {
            lock.unlock();
        }
    }

    public List<SqlQueryEvent> snapshotEvents() {
        lock.lock();
        try {
            if (entries.isEmpty()) {
                return List.of();
            }
            List<SqlQueryEvent> snapshot = new ArrayList<>(entries.size());
            for (SqlEntry entry : entries) {
                snapshot.add(entry.toEvent());
            }
            return List.copyOf(snapshot);
        } finally {
            lock.unlock();
        }
    }

    public double getTotalConnectionWaitMs() {
        lock.lock();
        try {
            return totalConnectionWaitNanos / 1_000_000.0;
        } finally {
            lock.unlock();
        }
    }

    public int getConnectionAcquisitions() {
        lock.lock();
        try {
            return connectionAcquisitions;
        } finally {
            lock.unlock();
        }
    }

    public int getTransactionCommits() {
        lock.lock();
        try {
            return transactionCommits;
        } finally {
            lock.unlock();
        }
    }

    public int getTransactionRollbacks() {
        lock.lock();
        try {
            return transactionRollbacks;
        } finally {
            lock.unlock();
        }
    }

    public int getTotalExecutedSqlCount() {
        lock.lock();
        try {
            return totalExecutedSqlCount;
        } finally {
            lock.unlock();
        }
    }

    public boolean isSqlTruncated() {
        lock.lock();
        try {
            return sqlTruncated;
        } finally {
            lock.unlock();
        }
    }

    static String inlineParameters(String sql, List<String> params) {
        if (params == null || params.isEmpty()) {
            return sql;
        }
        return inlineParameters(sql, toOneBasedMap(params));
    }

    static String inlineParameters(String sql, Map<Integer, String> params) {
        if (sql == null || sql.isEmpty() || params == null || params.isEmpty()) {
            return sql;
        }
        List<Token> tokens = SqlNormalizer.tokenize(sql);
        StringBuilder out = new StringBuilder(sql.length() + params.size() * 8);
        int paramIdx = 0;
        for (Token tok : tokens) {
            if (tok.type() == TokenType.PLACEHOLDER) {
                paramIdx++;
                String value = params.get(paramIdx);
                out.append(value != null ? value : "?");
            } else {
                out.append(tok.text());
            }
        }
        return out.toString();
    }

    private static Map<Integer, String> sanitizeParams(
            String sql,
            Map<Integer, String> rawParamsByIndex,
            boolean maskSensitive
    ) {
        if (rawParamsByIndex == null || rawParamsByIndex.isEmpty()) {
            return Map.of();
        }
        Set<Integer> sensitiveIndices = maskSensitive ? findSensitivePlaceholderIndices(sql) : Set.of();
        TreeMap<Integer, String> sorted = new TreeMap<>();
        for (Map.Entry<Integer, String> entry : rawParamsByIndex.entrySet()) {
            Integer idx = entry.getKey();
            if (idx == null || idx < 1) {
                continue;
            }
            String val = entry.getValue();
            if (val == null) {
                sorted.put(idx, "NULL");
                continue;
            }
            if (maskSensitive && (sensitiveIndices.contains(idx) || isSensitiveValue(val))) {
                sorted.put(idx, REDACTED_VALUE);
                continue;
            }
            sorted.put(idx, truncateParamValue(val));
        }
        return sorted;
    }

    private static Set<Integer> findSensitivePlaceholderIndices(String sql) {
        if (sql == null || sql.isEmpty()) {
            return Set.of();
        }
        List<Token> sig = SqlNormalizer.significantTokens(SqlNormalizer.tokenize(sql));
        if (sig.isEmpty()) {
            return Set.of();
        }

        // Map token index -> 1-based JDBC placeholder index for real '?' tokens.
        int[] placeholderAt = new int[sig.size()];
        int seen = 0;
        for (int i = 0; i < sig.size(); i++) {
            if (sig.get(i).type() == TokenType.PLACEHOLDER) {
                placeholderAt[i] = ++seen;
            }
        }
        if (seen == 0) {
            return Set.of();
        }

        Set<Integer> sensitive = new HashSet<>();
        markSensitiveInsertPlaceholders(sig, placeholderAt, sensitive);
        markSensitivePredicatePlaceholders(sig, placeholderAt, sensitive);
        return sensitive;
    }

    private static void markSensitiveInsertPlaceholders(
            List<Token> sig,
            int[] placeholderAt,
            Set<Integer> sensitive
    ) {
        for (int i = 0; i < sig.size(); i++) {
            if (!sig.get(i).isWord("INSERT")) {
                continue;
            }
            int pos = i + 1;
            while (pos < sig.size() && !sig.get(pos).isWord("INTO")) {
                if (sig.get(pos).isPunct(";")) {
                    break;
                }
                pos++;
            }
            if (pos >= sig.size() || !sig.get(pos).isWord("INTO")) {
                continue;
            }
            pos++;
            while (pos < sig.size() && (sig.get(pos).isWord("ONLY") || sig.get(pos).isWord("OR"))) {
                pos++;
            }
            // Skip qualified table name
            if (pos >= sig.size() || !sig.get(pos).isIdentifierLike()) {
                continue;
            }
            pos++;
            while (pos + 1 < sig.size() && sig.get(pos).isPunct(".") && sig.get(pos + 1).isIdentifierLike()) {
                pos += 2;
            }
            if (pos >= sig.size() || !sig.get(pos).isPunct("(")) {
                continue;
            }
            int colsClose = SqlNormalizer.findMatchingClose(sig, pos, "(", ")");
            if (colsClose < 0) {
                continue;
            }

            List<Boolean> sensitiveColumnFlags = parseInsertColumnFlags(sig, pos + 1, colsClose);
            if (sensitiveColumnFlags.isEmpty() || !sensitiveColumnFlags.contains(Boolean.TRUE)) {
                continue;
            }

            int valuesIdx = colsClose + 1;
            while (valuesIdx < sig.size() && !sig.get(valuesIdx).isWord("VALUES")) {
                if (sig.get(valuesIdx).isWord("SELECT") || sig.get(valuesIdx).isPunct(";")) {
                    valuesIdx = sig.size();
                    break;
                }
                valuesIdx++;
            }
            if (valuesIdx >= sig.size()) {
                continue;
            }

            int colCount = sensitiveColumnFlags.size();
            int tupleStart = valuesIdx + 1;
            while (tupleStart < sig.size() && sig.get(tupleStart).isPunct("(")) {
                int tupleClose = SqlNormalizer.findMatchingClose(sig, tupleStart, "(", ")");
                if (tupleClose < 0) {
                    break;
                }
                int slot = 0;
                int depth = 0;
                for (int k = tupleStart + 1; k < tupleClose; k++) {
                    Token tok = sig.get(k);
                    if (tok.isPunct("(") || tok.isPunct("[")) {
                        depth++;
                    } else if (tok.isPunct(")") || tok.isPunct("]")) {
                        depth = Math.max(0, depth - 1);
                    } else if (tok.isPunct(",") && depth == 0) {
                        slot++;
                    } else if (placeholderAt[k] > 0) {
                        int mappedCol = slot % colCount;
                        if (Boolean.TRUE.equals(sensitiveColumnFlags.get(mappedCol))) {
                            sensitive.add(placeholderAt[k]);
                        }
                    }
                }
                tupleStart = tupleClose + 1;
                if (tupleStart < sig.size() && sig.get(tupleStart).isPunct(",")) {
                    tupleStart++;
                } else {
                    break;
                }
            }
        }
    }

    private static List<Boolean> parseInsertColumnFlags(List<Token> sig, int from, int to) {
        List<Boolean> flags = new ArrayList<>();
        int i = from;
        while (i < to) {
            String lastIdent = null;
            int depth = 0;
            while (i < to) {
                Token tok = sig.get(i);
                if (tok.isPunct("(")) {
                    depth++;
                } else if (tok.isPunct(")")) {
                    depth = Math.max(0, depth - 1);
                } else if (tok.isPunct(",") && depth == 0) {
                    i++;
                    break;
                } else if (depth == 0 && tok.isIdentifierLike()) {
                    lastIdent = tok.text();
                }
                i++;
            }
            flags.add(isSensitiveColumnName(lastIdent));
        }
        return flags;
    }

    private static void markSensitivePredicatePlaceholders(
            List<Token> sig,
            int[] placeholderAt,
            Set<Integer> sensitive
    ) {
        // Handle IN (...) and NOT IN (...)
        for (int i = 0; i < sig.size(); i++) {
            if (sig.get(i).isWord("IN") && i + 1 < sig.size() && sig.get(i + 1).isPunct("(")) {
                int lhsIdx = i - 1;
                if (lhsIdx >= 0 && sig.get(lhsIdx).isWord("NOT")) {
                    lhsIdx--;
                }
                if (isSensitiveExpressionEndingAt(sig, lhsIdx)) {
                    int close = SqlNormalizer.findMatchingClose(sig, i + 1, "(", ")");
                    if (close > i + 1) {
                        for (int k = i + 2; k < close; k++) {
                            if (placeholderAt[k] > 0) {
                                sensitive.add(placeholderAt[k]);
                            }
                        }
                    }
                }
            }
        }

        // Handle =, !=, <>, LIKE, ILIKE (including SET col = ? and wrapped RHS like LOWER(?) / CAST(? AS text))
        for (int i = 0; i < sig.size(); i++) {
            if (placeholderAt[i] == 0) {
                continue;
            }
            int opIdx = i - 1;
            // Walk back across simple function wrappers such as LOWER(?) or CAST(? AS text)
            while (opIdx >= 1 && sig.get(opIdx).isPunct("(")
                    && sig.get(opIdx - 1).type() == TokenType.WORD
                    && VALUE_WRAPPERS.contains(sig.get(opIdx - 1).text().toUpperCase(Locale.ROOT))) {
                opIdx -= 2;
            }
            if (opIdx < 0) {
                continue;
            }
            Token op = sig.get(opIdx);
            boolean isSensitiveOp = op.isOperator("=") || op.isOperator("!=") || op.isOperator("<>")
                    || (op.type() == TokenType.WORD
                    && PREDICATE_KEYWORDS.contains(op.text().toUpperCase(Locale.ROOT)));
            if (!isSensitiveOp) {
                continue;
            }
            int lhsIdx = opIdx - 1;
            if (lhsIdx >= 0 && sig.get(lhsIdx).isWord("NOT")) {
                lhsIdx--;
            }
            if (isSensitiveExpressionEndingAt(sig, lhsIdx)) {
                sensitive.add(placeholderAt[i]);
            }
        }
    }

    private static boolean isSensitiveExpressionEndingAt(List<Token> sig, int endIdx) {
        if (endIdx < 0) {
            return false;
        }
        Token endTok = sig.get(endIdx);
        if (endTok.isIdentifierLike()) {
            return isSensitiveColumnName(endTok.text());
        }
        // Handle expressions like LOWER(password) = ? or COALESCE(u.api_key, '') = ?
        if (endTok.isPunct(")")) {
            int depth = 1;
            for (int i = endIdx - 1; i >= 0; i--) {
                Token tok = sig.get(i);
                if (tok.isPunct(")")) {
                    depth++;
                } else if (tok.isPunct("(")) {
                    depth--;
                    if (depth == 0) {
                        return false;
                    }
                } else if (tok.isIdentifierLike() && isSensitiveColumnName(tok.text())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isSensitiveColumnName(String rawIdentifier) {
        if (rawIdentifier == null || rawIdentifier.isBlank()) {
            return false;
        }
        String id = rawIdentifier
                .replace("`", "")
                .replace("\"", "")
                .replace("[", "")
                .replace("]", "");
        int dot = id.lastIndexOf('.');
        if (dot >= 0 && dot < id.length() - 1) {
            id = id.substring(dot + 1);
        }
        String snake = CAMEL_BOUNDARY.matcher(id).replaceAll("$1_$2").toLowerCase(Locale.ROOT);
        return SENSITIVE_COLUMN_TOKEN.matcher(snake).find();
    }

    private static boolean isSensitiveValue(String formattedVal) {
        String raw = unwrapSingleQuotes(formattedVal).trim();
        if (raw.isEmpty()) {
            return false;
        }
        return JWT_VALUE_PATTERN.matcher(raw).matches()
                || BCRYPT_VALUE_PATTERN.matcher(raw).matches()
                || ARGON2_VALUE_PATTERN.matcher(raw).matches()
                || BEARER_VALUE_PATTERN.matcher(raw).find();
    }

    private static String unwrapSingleQuotes(String val) {
        if (val.length() >= 2 && val.startsWith("'") && val.endsWith("'")) {
            return val.substring(1, val.length() - 1).replace("''", "'");
        }
        if (val.startsWith("'")) {
            return val.substring(1);
        }
        return val;
    }

    private static String truncateParamValue(String val) {
        if (val.length() <= MAX_PARAM_VALUE_LENGTH) {
            return val;
        }
        boolean quoted = val.startsWith("'");
        int end = MAX_PARAM_VALUE_LENGTH;
        if (quoted) {
            // Avoid splitting an escaped '' sequence in half at the truncation boundary.
            int trailingQuotes = 0;
            for (int i = end - 1; i > 0 && val.charAt(i) == '\''; i--) {
                trailingQuotes++;
            }
            if ((trailingQuotes & 1) == 1 && end > 1) {
                end--;
            }
            return val.substring(0, end) + "...'";
        }
        return val.substring(0, end) + "...";
    }

    private static Map<Integer, String> toOneBasedMap(List<String> rawParams) {
        if (rawParams == null || rawParams.isEmpty()) {
            return Map.of();
        }
        Map<Integer, String> map = new LinkedHashMap<>(rawParams.size());
        for (int i = 0; i < rawParams.size(); i++) {
            map.put(i + 1, rawParams.get(i));
        }
        return map;
    }

    private static List<String> toOrderedList(Map<Integer, String> paramsByIndex) {
        if (paramsByIndex == null || paramsByIndex.isEmpty()) {
            return List.of();
        }
        int maxIndex = 0;
        for (Integer idx : paramsByIndex.keySet()) {
            if (idx != null && idx > maxIndex) {
                maxIndex = idx;
            }
        }
        if (maxIndex == 0) {
            return List.of();
        }
        List<String> list = new ArrayList<>(maxIndex);
        for (int i = 1; i <= maxIndex; i++) {
            String value = paramsByIndex.get(i);
            list.add(value != null ? value : "?");
        }
        return List.copyOf(list);
    }

    private static final class SqlEntry {
        final int index;
        final String sql;
        final String renderedSql;
        final List<String> parameters;
        final String normalizedSql;
        final String operation;
        final String tableName;
        final double durationMs;
        final int batchSize;
        final AtomicLong rowCount;
        final String origin;
        final List<String> stackFrames;
        final boolean osivTriggered;
        final boolean failed;
        final String errorMessage;

        SqlEntry(
                int index,
                String sql,
                String renderedSql,
                List<String> parameters,
                String normalizedSql,
                String operation,
                String tableName,
                double durationMs,
                int batchSize,
                AtomicLong rowCount,
                String origin,
                List<String> stackFrames,
                boolean osivTriggered,
                boolean failed,
                String errorMessage
        ) {
            this.index = index;
            this.sql = sql;
            this.renderedSql = renderedSql;
            this.parameters = parameters;
            this.normalizedSql = normalizedSql;
            this.operation = operation;
            this.tableName = tableName;
            this.durationMs = durationMs;
            this.batchSize = batchSize;
            this.rowCount = rowCount;
            this.origin = origin;
            this.stackFrames = stackFrames;
            this.osivTriggered = osivTriggered;
            this.failed = failed;
            this.errorMessage = errorMessage;
        }

        SqlQueryEvent toEvent() {
            return new SqlQueryEvent(
                    index,
                    sql,
                    renderedSql,
                    parameters,
                    normalizedSql,
                    operation,
                    tableName,
                    durationMs,
                    batchSize,
                    false,
                    false,
                    false,
                    rowCount.get(),
                    origin,
                    stackFrames,
                    osivTriggered,
                    failed,
                    errorMessage
            );
        }
    }
}
