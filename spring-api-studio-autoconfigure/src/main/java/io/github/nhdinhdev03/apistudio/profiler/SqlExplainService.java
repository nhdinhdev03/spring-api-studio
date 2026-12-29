package io.github.nhdinhdev03.apistudio.profiler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.SqlExplainResult;
import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;
import io.github.nhdinhdev03.apistudio.profiler.SqlNormalizer.Token;
import io.github.nhdinhdev03.apistudio.profiler.SqlNormalizer.TokenType;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Opt-in, read-only SQL EXPLAIN runner that only explains captured SELECT statements from {@link StudioTraceStore}.
 */
public class SqlExplainService {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Pattern SQLITE_SCAN_PATTERN = Pattern.compile("(?i)\\bSCAN\\s+(?:TABLE\\s+)?(\\S+)");
    private static final Pattern MYSQL_TEXT_SCAN_PATTERN = Pattern.compile("(?i)Table scan on\\s+(\\S+)");

    private final DataSource dataSource;
    private final StudioTraceStore traceStore;
    private final boolean enabled;
    private final boolean analyze;
    private final int timeoutSeconds;

    public SqlExplainService(
            DataSource dataSource,
            StudioTraceStore traceStore,
            boolean enabled,
            boolean analyze,
            int timeoutSeconds
    ) {
        this.dataSource = dataSource;
        this.traceStore = traceStore;
        this.enabled = enabled;
        this.analyze = analyze;
        this.timeoutSeconds = Math.max(1, timeoutSeconds);
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Runs a dialect-aware EXPLAIN plan for the specified captured SELECT query.
     */
    public SqlExplainResult explain(String traceId, int queryIndex) {
        if (!enabled) {
            throw new IllegalStateException("SQL EXPLAIN is disabled. Enable spring.api-studio.sql-profiler.explain.enabled=true.");
        }
        if (dataSource == null) {
            throw new IllegalStateException("No DataSource available for SQL EXPLAIN.");
        }
        if (traceStore == null) {
            throw new NoSuchElementException("Trace not found: " + traceId);
        }

        ApiTraceRecord trace = traceStore.findById(traceId)
                .orElseThrow(() -> new NoSuchElementException("Trace not found: " + traceId));
        SqlQueryEvent query = findQuery(trace, queryIndex)
                .orElseThrow(() -> new NoSuchElementException(
                        "Query " + queryIndex + " not found in trace " + traceId));

        String sql = validateAndPrepareSql(query);

        StudioTraceContext previous = StudioTraceContextHolder.swap(null);
        long startNanos = System.nanoTime();
        String dialect = "generic";
        try (Connection conn = dataSource.getConnection()) {
            boolean originalReadOnly = safeIsReadOnly(conn);
            boolean originalAutoCommit = conn.getAutoCommit();
            boolean restoreReadOnly = false;
            boolean rollbackNeeded = false;
            try {
                restoreReadOnly = safeSetReadOnly(conn, true);
                if (analyze) {
                    conn.setAutoCommit(false);
                    rollbackNeeded = true;
                }

                String productName = conn.getMetaData().getDatabaseProductName();
                PlanCommand command = buildPlanCommand(productName, sql, analyze);
                dialect = command.dialect();

                String rawPlan = executeExplain(conn, command.sql());
                ParsedPlan parsed = parsePlan(command.dialect(), command.format(), rawPlan);
                double durationMs = NPlusOneAnalyzer.round2((System.nanoTime() - startNanos) / 1_000_000.0);

                return new SqlExplainResult(
                        command.dialect(),
                        command.format(),
                        rawPlan,
                        parsed.fullTableScanDetected(),
                        List.copyOf(parsed.warnings()),
                        parsed.estimatedCost(),
                        parsed.estimatedRows(),
                        durationMs
                );
            } finally {
                if (rollbackNeeded) {
                    safeRollback(conn);
                    safeSetAutoCommit(conn, originalAutoCommit);
                }
                if (restoreReadOnly) {
                    safeSetReadOnly(conn, originalReadOnly);
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to execute EXPLAIN (" + dialect + "): " + ex.getMessage(), ex);
        } finally {
            StudioTraceContextHolder.swap(previous);
        }
    }

    private static Optional<SqlQueryEvent> findQuery(ApiTraceRecord trace, int queryIndex) {
        if (trace.sqlQueries() == null) {
            return Optional.empty();
        }
        for (SqlQueryEvent event : trace.sqlQueries()) {
            if (event.index() == queryIndex) {
                return Optional.of(event);
            }
        }
        return Optional.empty();
    }

    private static String validateAndPrepareSql(SqlQueryEvent query) {
        String candidate = (query.renderedSql() != null && !query.renderedSql().isBlank())
                ? query.renderedSql()
                : query.sql();
        if (candidate == null || candidate.isBlank()) {
            throw new IllegalArgumentException("Captured SQL query is empty.");
        }
        if (candidate.contains("***REDACTED***")) {
            throw new IllegalArgumentException("Cannot EXPLAIN a query containing redacted parameters.");
        }

        String op = SqlNormalizer.extractOperation(candidate);
        if (!"SELECT".equals(op)) {
            throw new IllegalArgumentException("Only SELECT queries can be explained (got " + op + ").");
        }

        List<Token> sig = SqlNormalizer.significantTokens(SqlNormalizer.tokenize(candidate));
        boolean hasWith = false;
        for (Token t : sig) {
            if (t.isWord("WITH")) {
                hasWith = true;
                break;
            }
            if (!t.isPunct("(")) {
                break;
            }
        }
        int trailingSemicolonStart = -1;
        for (int i = 0; i < sig.size(); i++) {
            Token tok = sig.get(i);
            if (tok.isPunct(";")) {
                if (i < sig.size() - 1) {
                    throw new IllegalArgumentException("Multi-statement SQL is not allowed for EXPLAIN.");
                }
                trailingSemicolonStart = tok.start();
            } else if (tok.type() == TokenType.PLACEHOLDER) {
                throw new IllegalArgumentException(
                        "Cannot EXPLAIN a query with unbound '?' placeholders. Enable capture-parameters.");
            } else if (hasWith && i > 0 && sig.get(i - 1).isPunct("(") && isWriteKeyword(tok)) {
                throw new IllegalArgumentException(
                        "Writable CTE / data-modifying subquery (" + tok.text() + ") is not allowed for EXPLAIN.");
            }
        }

        String prepared = trailingSemicolonStart >= 0
                ? candidate.substring(0, trailingSemicolonStart)
                : candidate;
        return prepared.trim();
    }

    private static boolean isWriteKeyword(Token tok) {
        return tok.isWord("INSERT") || tok.isWord("UPDATE") || tok.isWord("DELETE")
                || tok.isWord("MERGE") || tok.isWord("CREATE") || tok.isWord("ALTER")
                || tok.isWord("DROP") || tok.isWord("TRUNCATE");
    }

    private String executeExplain(Connection conn, String explainSql) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.setQueryTimeout(timeoutSeconds);
            try (ResultSet rs = stmt.executeQuery(explainSql)) {
                ResultSetMetaData meta = rs.getMetaData();
                int cols = meta.getColumnCount();
                StringBuilder out = new StringBuilder();
                boolean firstRow = true;
                while (rs.next()) {
                    if (!firstRow) {
                        out.append('\n');
                    }
                    firstRow = false;
                    for (int col = 1; col <= cols; col++) {
                        if (col > 1) {
                            out.append(" | ");
                        }
                        String value = rs.getString(col);
                        if (value != null) {
                            out.append(value);
                        }
                    }
                }
                return out.toString();
            }
        }
    }

    private static PlanCommand buildPlanCommand(String rawProductName, String selectSql, boolean analyze) {
        String product = rawProductName == null ? "" : rawProductName.toLowerCase(Locale.ROOT);
        if (product.contains("postgresql")) {
            String prefix = analyze
                    ? "EXPLAIN (ANALYZE true, FORMAT JSON, COSTS true) "
                    : "EXPLAIN (FORMAT JSON, COSTS true) ";
            return new PlanCommand("postgresql", "json", prefix + selectSql);
        }
        if (product.contains("mariadb")) {
            String prefix = analyze ? "ANALYZE FORMAT=JSON " : "EXPLAIN FORMAT=JSON ";
            return new PlanCommand("mariadb", "json", prefix + selectSql);
        }
        if (product.contains("mysql")) {
            if (analyze) {
                return new PlanCommand("mysql", "text", "EXPLAIN ANALYZE " + selectSql);
            }
            return new PlanCommand("mysql", "json", "EXPLAIN FORMAT=JSON " + selectSql);
        }
        if (product.contains("h2")) {
            String prefix = analyze ? "EXPLAIN ANALYZE " : "EXPLAIN ";
            return new PlanCommand("h2", "text", prefix + selectSql);
        }
        if (product.contains("sqlite")) {
            return new PlanCommand("sqlite", "text", "EXPLAIN QUERY PLAN " + selectSql);
        }
        return new PlanCommand("generic", "text", "EXPLAIN " + selectSql);
    }

    private static ParsedPlan parsePlan(String dialect, String format, String rawPlan) {
        if (rawPlan == null || rawPlan.isBlank()) {
            return new ParsedPlan(false, List.of(), null, null);
        }
        if ("json".equals(format)) {
            if ("postgresql".equals(dialect)) {
                return parsePostgresJson(rawPlan);
            }
            if ("mysql".equals(dialect) || "mariadb".equals(dialect)) {
                return parseMysqlJson(rawPlan);
            }
        }
        return switch (dialect) {
            case "h2" -> parseH2Text(rawPlan);
            case "sqlite" -> parseSqliteText(rawPlan);
            case "mysql" -> parseMysqlAnalyzeText(rawPlan);
            default -> parseGenericText(rawPlan);
        };
    }

    private static ParsedPlan parsePostgresJson(String rawPlan) {
        List<String> warnings = new ArrayList<>();
        boolean[] fullScan = {false};
        Double estimatedCost = null;
        Long estimatedRows = null;
        try {
            JsonNode root = OBJECT_MAPPER.readTree(rawPlan);
            JsonNode topPlan = root.isArray() && !root.isEmpty() ? root.get(0).path("Plan") : root.path("Plan");
            if (!topPlan.isMissingNode() && topPlan.isObject()) {
                if (topPlan.has("Total Cost") && topPlan.get("Total Cost").isNumber()) {
                    estimatedCost = topPlan.get("Total Cost").asDouble();
                }
                if (topPlan.has("Plan Rows") && topPlan.get("Plan Rows").isNumber()) {
                    estimatedRows = topPlan.get("Plan Rows").asLong();
                }
                walkPostgresPlan(topPlan, fullScan, warnings);
            }
        } catch (Exception ignored) {
            return parseGenericText(rawPlan);
        }
        return new ParsedPlan(fullScan[0], warnings, estimatedCost, estimatedRows);
    }

    private static void walkPostgresPlan(JsonNode node, boolean[] fullScan, List<String> warnings) {
        String nodeType = node.path("Node Type").asText("");
        if ("Seq Scan".equalsIgnoreCase(nodeType)) {
            fullScan[0] = true;
            String relation = node.path("Relation Name").asText("table");
            String filter = node.path("Filter").asText("");
            if (!filter.isEmpty()) {
                warnings.add("Sequential scan on '" + relation + "' with filter " + filter);
            } else {
                warnings.add("Sequential scan on '" + relation + "'");
            }
        }
        long removedByFilter = node.path("Rows Removed by Filter").asLong(0L);
        if (removedByFilter > 100) {
            String relation = node.path("Relation Name").asText(nodeType);
            warnings.add("Filter removed " + removedByFilter + " rows on '" + relation + "'");
        }
        JsonNode children = node.path("Plans");
        if (children.isArray()) {
            for (JsonNode child : children) {
                walkPostgresPlan(child, fullScan, warnings);
            }
        }
    }

    private static ParsedPlan parseMysqlJson(String rawPlan) {
        List<String> warnings = new ArrayList<>();
        boolean[] fullScan = {false};
        Double[] estimatedCost = {null};
        Long[] estimatedRows = {null};
        try {
            JsonNode root = OBJECT_MAPPER.readTree(rawPlan);
            walkMysqlJson(root, fullScan, warnings, estimatedCost, estimatedRows);
        } catch (Exception ignored) {
            return parseGenericText(rawPlan);
        }
        return new ParsedPlan(fullScan[0], warnings, estimatedCost[0], estimatedRows[0]);
    }

    private static void walkMysqlJson(
            JsonNode node,
            boolean[] fullScan,
            List<String> warnings,
            Double[] estimatedCost,
            Long[] estimatedRows
    ) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return;
        }
        if (node.isObject()) {
            if (estimatedCost[0] == null && node.has("query_cost")) {
                estimatedCost[0] = parseNullableDouble(node.get("query_cost"));
            }
            if (node.has("access_type") && "ALL".equalsIgnoreCase(node.get("access_type").asText())) {
                fullScan[0] = true;
                String table = node.path("table_name").asText("table");
                warnings.add("Full table scan (access_type=ALL) on '" + table + "'");
            }
            if (node.has("rows_examined_per_scan") && node.get("rows_examined_per_scan").isNumber()) {
                long rows = node.get("rows_examined_per_scan").asLong();
                estimatedRows[0] = estimatedRows[0] == null ? rows : Math.max(estimatedRows[0], rows);
            } else if (node.has("rows") && node.get("rows").isNumber()) {
                long rows = node.get("rows").asLong();
                estimatedRows[0] = estimatedRows[0] == null ? rows : Math.max(estimatedRows[0], rows);
            }
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                walkMysqlJson(fields.next().getValue(), fullScan, warnings, estimatedCost, estimatedRows);
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                walkMysqlJson(child, fullScan, warnings, estimatedCost, estimatedRows);
            }
        }
    }

    private static ParsedPlan parseH2Text(String rawPlan) {
        List<String> warnings = new ArrayList<>();
        String lower = rawPlan.toLowerCase(Locale.ROOT);
        boolean fullScan = lower.contains("tablescan") || lower.contains("table scan");
        if (fullScan) {
            warnings.add("Full table scan detected in H2 execution plan.");
        }
        return new ParsedPlan(fullScan, warnings, null, null);
    }

    private static ParsedPlan parseSqliteText(String rawPlan) {
        List<String> warnings = new ArrayList<>();
        boolean fullScan = false;
        for (String line : rawPlan.split("\\R")) {
            Matcher matcher = SQLITE_SCAN_PATTERN.matcher(line);
            if (matcher.find()) {
                fullScan = true;
                warnings.add("Full table scan on '" + matcher.group(1) + "'");
            }
        }
        return new ParsedPlan(fullScan, warnings, null, null);
    }

    private static ParsedPlan parseMysqlAnalyzeText(String rawPlan) {
        List<String> warnings = new ArrayList<>();
        boolean fullScan = false;
        Matcher matcher = MYSQL_TEXT_SCAN_PATTERN.matcher(rawPlan);
        while (matcher.find()) {
            fullScan = true;
            warnings.add("Table scan on '" + matcher.group(1) + "'");
        }
        return new ParsedPlan(fullScan, warnings, null, null);
    }

    private static ParsedPlan parseGenericText(String rawPlan) {
        List<String> warnings = new ArrayList<>();
        String lower = rawPlan.toLowerCase(Locale.ROOT);
        boolean fullScan = lower.contains("seq scan")
                || lower.contains("table scan")
                || lower.contains("tablescan")
                || lower.contains("full scan");
        if (fullScan) {
            warnings.add("Potential full table scan detected in execution plan.");
        }
        return new ParsedPlan(fullScan, warnings, null, null);
    }

    private static Double parseNullableDouble(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.asDouble();
        }
        try {
            return Double.parseDouble(node.asText().trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static boolean safeIsReadOnly(Connection conn) {
        try {
            return conn.isReadOnly();
        } catch (SQLException ignored) {
            return false;
        }
    }

    private static boolean safeSetReadOnly(Connection conn, boolean readOnly) {
        try {
            conn.setReadOnly(readOnly);
            return true;
        } catch (SQLFeatureNotSupportedException ignored) {
            return false;
        } catch (SQLException ignored) {
            return false;
        }
    }

    private static void safeRollback(Connection conn) {
        try {
            conn.rollback();
        } catch (SQLException ignored) {
            // Preserve original execution exception if any.
        }
    }

    private static void safeSetAutoCommit(Connection conn, boolean autoCommit) {
        try {
            conn.setAutoCommit(autoCommit);
        } catch (SQLException ignored) {
            // Preserve original execution exception if any.
        }
    }

    private record PlanCommand(String dialect, String format, String sql) {
    }

    private record ParsedPlan(
            boolean fullTableScanDetected,
            List<String> warnings,
            Double estimatedCost,
            Long estimatedRows
    ) {
    }
}
