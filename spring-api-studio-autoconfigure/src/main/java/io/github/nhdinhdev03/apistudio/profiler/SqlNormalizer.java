package io.github.nhdinhdev03.apistudio.profiler;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Normalizes SQL statements for N+1 grouping and extracts operation/table metadata.
 */
public final class SqlNormalizer {

    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("--[^\\r\\n]*");
    private static final Pattern STRING_LITERAL = Pattern.compile("'(?:''|[^'])*'");
    private static final Pattern NUMBER_LITERAL = Pattern.compile("(?<![A-Za-z0-9_])\\d+(?:\\.\\d+)?(?![A-Za-z0-9_])");
    private static final Pattern IN_CLAUSE = Pattern.compile("(?i)\\bIN\\s*\\(\\s*\\?(?:\\s*,\\s*\\?)*\\s*\\)");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private static final Pattern FROM_TABLE = Pattern.compile("(?i)\\bFROM\\s+([`\"\\[]?[A-Za-z0-9_.$]+[`\"\\]]?)");
    private static final Pattern INTO_TABLE = Pattern.compile("(?i)\\bINTO\\s+([`\"\\[]?[A-Za-z0-9_.$]+[`\"\\]]?)");
    private static final Pattern UPDATE_TABLE = Pattern.compile("(?i)^\\s*UPDATE\\s+([`\"\\[]?[A-Za-z0-9_.$]+[`\"\\]]?)");
    private static final Pattern DELETE_TABLE = Pattern.compile("(?i)^\\s*DELETE\\s+(?:FROM\\s+)?([`\"\\[]?[A-Za-z0-9_.$]+[`\"\\]]?)");

    private SqlNormalizer() {
    }

    /**
     * Produces a canonical SQL string with literal values collapsed into placeholders.
     */
    public static String normalize(String rawSql) {
        if (rawSql == null || rawSql.isBlank()) {
            return "";
        }
        String sql = BLOCK_COMMENT.matcher(rawSql).replaceAll(" ");
        sql = LINE_COMMENT.matcher(sql).replaceAll(" ");
        sql = STRING_LITERAL.matcher(sql).replaceAll("?");
        sql = NUMBER_LITERAL.matcher(sql).replaceAll("?");
        sql = IN_CLAUSE.matcher(sql).replaceAll("IN (?)");
        sql = WHITESPACE.matcher(sql).replaceAll(" ").trim();
        return sql;
    }

    /**
     * Cleans whitespace in raw SQL for readable display while retaining structure.
     */
    public static String cleanDisplay(String rawSql) {
        if (rawSql == null) {
            return "";
        }
        return WHITESPACE.matcher(rawSql).replaceAll(" ").trim();
    }

    /**
     * Determines the high-level SQL operation name.
     */
    public static String extractOperation(String sql) {
        if (sql == null || sql.isBlank()) {
            return "OTHER";
        }
        String cleaned = BLOCK_COMMENT.matcher(sql).replaceAll(" ");
        cleaned = LINE_COMMENT.matcher(cleaned).replaceAll(" ").trim();
        if (cleaned.isEmpty()) {
            return "OTHER";
        }
        String upper = cleaned.toUpperCase(Locale.ROOT);
        if (upper.startsWith("SELECT") || upper.startsWith("WITH")) {
            return "SELECT";
        }
        if (upper.startsWith("INSERT")) {
            return "INSERT";
        }
        if (upper.startsWith("UPDATE")) {
            return "UPDATE";
        }
        if (upper.startsWith("DELETE")) {
            return "DELETE";
        }
        if (upper.startsWith("CREATE") || upper.startsWith("ALTER")
                || upper.startsWith("DROP") || upper.startsWith("TRUNCATE")) {
            return "DDL";
        }
        return "OTHER";
    }

    /**
     * Extracts the primary table name referenced by the query, stripped of quotes and schema prefix.
     */
    public static String extractTableName(String sql, String operation) {
        if (sql == null || sql.isBlank()) {
            return "unknown";
        }
        String op = (operation == null || operation.isBlank()) ? extractOperation(sql) : operation;
        Matcher matcher = switch (op) {
            case "INSERT" -> INTO_TABLE.matcher(sql);
            case "UPDATE" -> UPDATE_TABLE.matcher(sql);
            case "DELETE" -> DELETE_TABLE.matcher(sql);
            default -> FROM_TABLE.matcher(sql);
        };
        if (matcher.find()) {
            return cleanIdentifier(matcher.group(1));
        }
        Matcher fallback = FROM_TABLE.matcher(sql);
        if (fallback.find()) {
            return cleanIdentifier(fallback.group(1));
        }
        return "unknown";
    }

    private static String cleanIdentifier(String raw) {
        String id = raw.trim()
                .replace("`", "")
                .replace("\"", "")
                .replace("[", "")
                .replace("]", "");
        int lastDot = id.lastIndexOf('.');
        if (lastDot >= 0 && lastDot < id.length() - 1) {
            id = id.substring(lastDot + 1);
        }
        return id.toLowerCase(Locale.ROOT);
    }
}
