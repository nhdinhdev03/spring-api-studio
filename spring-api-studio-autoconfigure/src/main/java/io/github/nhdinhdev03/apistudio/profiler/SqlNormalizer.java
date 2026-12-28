package io.github.nhdinhdev03.apistudio.profiler;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Single-pass quote/comment-aware SQL lexical scanner, normalizer, and metadata extractor.
 */
public final class SqlNormalizer {

    enum TokenType {
        WHITESPACE,
        LINE_COMMENT,
        BLOCK_COMMENT,
        STRING,
        DOLLAR_STRING,
        IDENTIFIER,
        WORD,
        NUMBER,
        PLACEHOLDER,
        PG_PLACEHOLDER,
        OPERATOR,
        PUNCT
    }

    record Token(TokenType type, int start, int end, String text) {
        boolean isTrivia() {
            return type == TokenType.WHITESPACE
                    || type == TokenType.LINE_COMMENT
                    || type == TokenType.BLOCK_COMMENT;
        }

        boolean isWord(String keyword) {
            return type == TokenType.WORD && text.equalsIgnoreCase(keyword);
        }

        boolean isIdentifierLike() {
            return type == TokenType.WORD || type == TokenType.IDENTIFIER;
        }

        boolean isPunct(String symbol) {
            return type == TokenType.PUNCT && text.equals(symbol);
        }

        boolean isOperator(String symbol) {
            return type == TokenType.OPERATOR && text.equals(symbol);
        }
    }

    private static final Set<String> UNARY_SIGN_PREV_KEYWORDS = Set.of(
            "SELECT", "WHERE", "AND", "OR", "NOT", "VALUES", "SET", "CASE", "WHEN",
            "THEN", "ELSE", "RETURN", "RETURNING", "HAVING", "ON", "DEFAULT", "LIKE",
            "ILIKE", "BETWEEN", "IS", "LIMIT", "OFFSET", "BY", "IN"
    );

    private static final Set<String> SPACE_BEFORE_PAREN_KEYWORDS = Set.of(
            "IN", "VALUES", "AND", "OR", "ON", "FROM", "JOIN", "WHERE", "EXISTS",
            "NOT", "AS", "SET", "INTO", "UNION", "INTERSECT", "EXCEPT", "ALL",
            "SELECT", "HAVING", "CASE", "WHEN", "THEN", "ELSE", "LIMIT", "OFFSET",
            "BY", "OVER", "USING", "WITH", "SOME", "RETURNING"
    );

    private static final Set<String> FROM_FUNC_KEYWORDS = Set.of("EXTRACT", "TRIM", "SUBSTRING");

    private SqlNormalizer() {
    }

    /**
     * Produces a canonical SQL string with literals collapsed into placeholders and repeated list values compacted.
     */
    public static String normalize(String rawSql) {
        if (rawSql == null || rawSql.isBlank()) {
            return "";
        }
        List<Token> sig = significantTokens(tokenize(rawSql));
        if (sig.isEmpty()) {
            return "";
        }

        List<NormToken> normalized = new ArrayList<>(sig.size());
        for (int i = 0; i < sig.size(); i++) {
            Token tok = sig.get(i);
            switch (tok.type()) {
                case STRING, DOLLAR_STRING, NUMBER, PLACEHOLDER, PG_PLACEHOLDER ->
                        normalized.add(NormToken.placeholder());
                case OPERATOR -> {
                    if ((tok.text().equals("-") || tok.text().equals("+"))
                            && i + 1 < sig.size()
                            && sig.get(i + 1).type() == TokenType.NUMBER
                            && isUnarySignPosition(i == 0 ? null : sig.get(i - 1))) {
                        normalized.add(NormToken.placeholder());
                        i++;
                    } else {
                        normalized.add(NormToken.of(tok.type(), tok.text()));
                    }
                }
                default -> normalized.add(NormToken.of(tok.type(), tok.text()));
            }
        }

        List<NormToken> collapsed = collapseVariableLists(normalized);
        return formatTokens(collapsed);
    }

    /**
     * Strips {@code --} line comments safely and collapses whitespace outside literals and identifiers for display.
     */
    public static String cleanDisplay(String rawSql) {
        if (rawSql == null || rawSql.isEmpty()) {
            return "";
        }
        List<Token> tokens = tokenize(rawSql);
        StringBuilder out = new StringBuilder(rawSql.length());
        boolean pendingSpace = false;

        for (Token tok : tokens) {
            if (tok.type() == TokenType.LINE_COMMENT || tok.type() == TokenType.WHITESPACE) {
                if (out.length() > 0) {
                    pendingSpace = true;
                }
                continue;
            }
            if (tok.type() == TokenType.BLOCK_COMMENT) {
                if (pendingSpace) {
                    out.append(' ');
                    pendingSpace = false;
                }
                appendCollapsedWhitespace(out, tok.text());
                continue;
            }
            if (pendingSpace) {
                out.append(' ');
                pendingSpace = false;
            }
            out.append(tok.text());
        }
        return out.toString().trim();
    }

    /**
     * Returns 0-based character offsets of real JDBC {@code ?} placeholders, skipping literals,
     * identifiers, comments, and PostgreSQL {@code ??} operators.
     */
    public static List<Integer> findPlaceholderPositions(String sql) {
        if (sql == null || sql.isEmpty()) {
            return List.of();
        }
        List<Token> tokens = tokenize(sql);
        List<Integer> positions = new ArrayList<>();
        for (Token tok : tokens) {
            if (tok.type() == TokenType.PLACEHOLDER) {
                positions.add(tok.start());
            }
        }
        return positions;
    }

    /**
     * Determines the high-level SQL operation name, including writable CTEs and parenthesized queries.
     */
    public static String extractOperation(String sql) {
        if (sql == null || sql.isBlank()) {
            return "OTHER";
        }
        List<Token> sig = significantTokens(tokenize(sql));
        if (sig.isEmpty()) {
            return "OTHER";
        }

        int idx = skipLeadingOpenParens(sig, 0);
        if (idx >= sig.size()) {
            return "OTHER";
        }

        if (sig.get(idx).isWord("WITH")) {
            int mainIdx = skipCtes(sig, idx);
            mainIdx = skipLeadingOpenParens(sig, mainIdx);
            if (mainIdx < sig.size()) {
                return mapKeywordToOperation(sig.get(mainIdx));
            }
            return "SELECT";
        }
        return mapKeywordToOperation(sig.get(idx));
    }

    /**
     * Extracts the primary table name referenced by the query, stripped of quotes and schema prefix.
     */
    public static String extractTableName(String sql, String operation) {
        if (sql == null || sql.isBlank()) {
            return "unknown";
        }
        List<Token> sig = significantTokens(tokenize(sql));
        if (sig.isEmpty()) {
            return "unknown";
        }
        String op = (operation == null || operation.isBlank()) ? extractOperation(sql) : operation;

        int start = skipLeadingOpenParens(sig, 0);
        if (start < sig.size() && sig.get(start).isWord("WITH")) {
            start = skipCtes(sig, start);
            start = skipLeadingOpenParens(sig, start);
        }

        String found = switch (op) {
            case "INSERT" -> extractInsertTable(sig, start);
            case "UPDATE" -> extractUpdateTable(sig, start);
            case "DELETE" -> extractDeleteTable(sig, start);
            default -> extractFromTable(sig, start);
        };
        if (found != null) {
            return found;
        }
        String fallback = extractFromTable(sig, start);
        if (fallback != null) {
            return fallback;
        }
        // Fallback across whole query (e.g. CTE definitions if main SELECT has no FROM)
        String fullFallback = extractFromTable(sig, 0);
        return fullFallback != null ? fullFallback : "unknown";
    }

    /**
     * Tokenizes SQL in a single pass with zero regex backtracking.
     */
    static List<Token> tokenize(String sql) {
        int len = sql.length();
        List<Token> tokens = new ArrayList<>(Math.max(8, len / 4));
        int i = 0;
        String lastSignificantWord = null;

        while (i < len) {
            char c = sql.charAt(i);

            // Whitespace
            if (Character.isWhitespace(c)) {
                int start = i++;
                while (i < len && Character.isWhitespace(sql.charAt(i))) {
                    i++;
                }
                tokens.add(new Token(TokenType.WHITESPACE, start, i, sql.substring(start, i)));
                continue;
            }

            // Line comment: -- ...
            if (c == '-' && i + 1 < len && sql.charAt(i + 1) == '-') {
                int start = i;
                i += 2;
                while (i < len && sql.charAt(i) != '\n' && sql.charAt(i) != '\r') {
                    i++;
                }
                tokens.add(new Token(TokenType.LINE_COMMENT, start, i, sql.substring(start, i)));
                continue;
            }

            // Block comment: /* ... */ (supports nesting)
            if (c == '/' && i + 1 < len && sql.charAt(i + 1) == '*') {
                int start = i;
                i += 2;
                int depth = 1;
                while (i < len && depth > 0) {
                    if (sql.charAt(i) == '/' && i + 1 < len && sql.charAt(i + 1) == '*') {
                        depth++;
                        i += 2;
                    } else if (sql.charAt(i) == '*' && i + 1 < len && sql.charAt(i + 1) == '/') {
                        depth--;
                        i += 2;
                    } else {
                        i++;
                    }
                }
                tokens.add(new Token(TokenType.BLOCK_COMMENT, start, i, sql.substring(start, i)));
                continue;
            }

            // Single-quoted string literal (supports '' and \')
            if (c == '\'') {
                int start = i++;
                while (i < len) {
                    char ch = sql.charAt(i);
                    if (ch == '\\' && i + 1 < len) {
                        i += 2;
                    } else if (ch == '\'') {
                        i++;
                        if (i < len && sql.charAt(i) == '\'') {
                            i++;
                        } else {
                            break;
                        }
                    } else {
                        i++;
                    }
                }
                tokens.add(new Token(TokenType.STRING, start, i, sql.substring(start, i)));
                lastSignificantWord = null;
                continue;
            }

            // Double-quoted identifier
            if (c == '"') {
                int end = scanQuoted(sql, i, '"');
                tokens.add(new Token(TokenType.IDENTIFIER, i, end, sql.substring(i, end)));
                i = end;
                lastSignificantWord = null;
                continue;
            }

            // Backtick-quoted identifier
            if (c == '`') {
                int end = scanQuoted(sql, i, '`');
                tokens.add(new Token(TokenType.IDENTIFIER, i, end, sql.substring(i, end)));
                i = end;
                lastSignificantWord = null;
                continue;
            }

            // Bracket identifier vs PostgreSQL ARRAY[...]
            if (c == '[') {
                if (shouldTreatAsBracketIdentifier(sql, i, lastSignificantWord)) {
                    int end = scanBracketIdentifier(sql, i);
                    tokens.add(new Token(TokenType.IDENTIFIER, i, end, sql.substring(i, end)));
                    i = end;
                } else {
                    tokens.add(new Token(TokenType.PUNCT, i, i + 1, "["));
                    i++;
                }
                lastSignificantWord = null;
                continue;
            }

            // PostgreSQL dollar-quoting ($tag$...$tag$, $$...$$) or positional parameter ($1)
            if (c == '$') {
                int dollarTagEnd = findDollarTagEnd(sql, i);
                if (dollarTagEnd > i) {
                    String tag = sql.substring(i, dollarTagEnd);
                    int close = sql.indexOf(tag, dollarTagEnd);
                    int end = close >= 0 ? close + tag.length() : len;
                    tokens.add(new Token(TokenType.DOLLAR_STRING, i, end, sql.substring(i, end)));
                    i = end;
                    lastSignificantWord = null;
                    continue;
                }
                if (i + 1 < len && isAsciiDigit(sql.charAt(i + 1))) {
                    int start = i++;
                    while (i < len && isAsciiDigit(sql.charAt(i))) {
                        i++;
                    }
                    tokens.add(new Token(TokenType.PG_PLACEHOLDER, start, i, sql.substring(start, i)));
                    lastSignificantWord = null;
                    continue;
                }
            }

            // JDBC placeholder ? vs PostgreSQL JSONB ??
            if (c == '?') {
                if (i + 1 < len && sql.charAt(i + 1) == '?') {
                    tokens.add(new Token(TokenType.OPERATOR, i, i + 2, "??"));
                    i += 2;
                } else {
                    tokens.add(new Token(TokenType.PLACEHOLDER, i, i + 1, "?"));
                    i++;
                }
                lastSignificantWord = null;
                continue;
            }

            // Numbers (hex 0xFF, decimal 12.34, leading dot .5, scientific 1.5e-3)
            if (isAsciiDigit(c) || (c == '.' && i + 1 < len && isAsciiDigit(sql.charAt(i + 1)))) {
                int start = i;
                if (c == '0' && i + 1 < len && (sql.charAt(i + 1) == 'x' || sql.charAt(i + 1) == 'X')) {
                    i += 2;
                    while (i < len && isHexDigit(sql.charAt(i))) {
                        i++;
                    }
                } else {
                    boolean sawDot = false;
                    if (c == '.') {
                        sawDot = true;
                        i++;
                    }
                    while (i < len && isAsciiDigit(sql.charAt(i))) {
                        i++;
                    }
                    if (!sawDot && i < len && sql.charAt(i) == '.'
                            && i + 1 < len && isAsciiDigit(sql.charAt(i + 1))) {
                        i++;
                        while (i < len && isAsciiDigit(sql.charAt(i))) {
                            i++;
                        }
                    }
                    if (i < len && (sql.charAt(i) == 'e' || sql.charAt(i) == 'E')) {
                        int exp = i + 1;
                        if (exp < len && (sql.charAt(exp) == '+' || sql.charAt(exp) == '-')) {
                            exp++;
                        }
                        if (exp < len && isAsciiDigit(sql.charAt(exp))) {
                            i = exp;
                            while (i < len && isAsciiDigit(sql.charAt(i))) {
                                i++;
                            }
                        }
                    }
                }
                tokens.add(new Token(TokenType.NUMBER, start, i, sql.substring(start, i)));
                lastSignificantWord = null;
                continue;
            }

            // Unquoted words / keywords / identifiers
            if (isWordStart(c)) {
                int start = i++;
                while (i < len && isWordPart(sql.charAt(i))) {
                    i++;
                }
                String word = sql.substring(start, i);
                tokens.add(new Token(TokenType.WORD, start, i, word));
                lastSignificantWord = word;
                continue;
            }

            // Multi-char operators
            if (i + 1 < len) {
                String two = sql.substring(i, i + 2);
                if (two.equals("::") || two.equals("!=") || two.equals("<>")
                        || two.equals("<=") || two.equals(">=") || two.equals("||")) {
                    tokens.add(new Token(TokenType.OPERATOR, i, i + 2, two));
                    i += 2;
                    lastSignificantWord = null;
                    continue;
                }
            }

            // Punctuation & single-char operators
            if (c == '(' || c == ')' || c == ']' || c == ',' || c == ';' || c == '.') {
                tokens.add(new Token(TokenType.PUNCT, i, i + 1, String.valueOf(c)));
            } else {
                tokens.add(new Token(TokenType.OPERATOR, i, i + 1, String.valueOf(c)));
            }
            i++;
            lastSignificantWord = null;
        }
        return tokens;
    }

    static List<Token> significantTokens(List<Token> tokens) {
        List<Token> result = new ArrayList<>(tokens.size());
        for (Token tok : tokens) {
            if (!tok.isTrivia()) {
                result.add(tok);
            }
        }
        return result;
    }

    static int findMatchingClose(List<Token> tokens, int openIdx, String openSymbol, String closeSymbol) {
        int depth = 0;
        for (int i = openIdx; i < tokens.size(); i++) {
            Token tok = tokens.get(i);
            if (tok.isPunct(openSymbol)) {
                depth++;
            } else if (tok.isPunct(closeSymbol)) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    static String cleanIdentifier(String raw) {
        if (raw == null) {
            return "unknown";
        }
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

    private static boolean shouldTreatAsBracketIdentifier(String sql, int openIdx, String lastWord) {
        if (lastWord != null && lastWord.equalsIgnoreCase("ARRAY")) {
            return false;
        }
        int close = sql.indexOf(']', openIdx + 1);
        if (close < 0) {
            return false;
        }
        for (int j = openIdx + 1; j < close; j++) {
            char ch = sql.charAt(j);
            if (ch == '?' || ch == ',' || ch == '\'' || ch == '[' || ch == '\n' || ch == '\r') {
                return false;
            }
        }
        return close > openIdx + 1;
    }

    private static int scanQuoted(String sql, int start, char quote) {
        int len = sql.length();
        int i = start + 1;
        while (i < len) {
            if (sql.charAt(i) == quote) {
                i++;
                if (i < len && sql.charAt(i) == quote) {
                    i++;
                } else {
                    break;
                }
            } else {
                i++;
            }
        }
        return i;
    }

    private static int scanBracketIdentifier(String sql, int start) {
        int len = sql.length();
        int i = start + 1;
        while (i < len) {
            if (sql.charAt(i) == ']') {
                i++;
                if (i < len && sql.charAt(i) == ']') {
                    i++;
                } else {
                    break;
                }
            } else {
                i++;
            }
        }
        return i;
    }

    private static int findDollarTagEnd(String sql, int start) {
        int len = sql.length();
        if (start + 1 >= len) {
            return -1;
        }
        if (sql.charAt(start + 1) == '$') {
            return start + 2;
        }
        if (!isWordStart(sql.charAt(start + 1))) {
            return -1;
        }
        int i = start + 2;
        while (i < len) {
            char ch = sql.charAt(i);
            if (!isWordStart(ch) && !isAsciiDigit(ch)) {
                break;
            }
            i++;
        }
        if (i < len && sql.charAt(i) == '$') {
            return i + 1;
        }
        return -1;
    }

    private static boolean isUnarySignPosition(Token prev) {
        if (prev == null) {
            return true;
        }
        if (prev.type() == TokenType.OPERATOR) {
            return true;
        }
        if (prev.isPunct("(") || prev.isPunct("[") || prev.isPunct(",") || prev.isPunct(";")) {
            return true;
        }
        return prev.type() == TokenType.WORD
                && UNARY_SIGN_PREV_KEYWORDS.contains(prev.text().toUpperCase(Locale.ROOT));
    }

    private static void appendCollapsedWhitespace(StringBuilder out, String text) {
        boolean inWs = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch)) {
                if (!inWs) {
                    out.append(' ');
                    inWs = true;
                }
            } else {
                out.append(ch);
                inWs = false;
            }
        }
    }

    private static int skipLeadingOpenParens(List<Token> sig, int start) {
        int idx = start;
        while (idx < sig.size() && sig.get(idx).isPunct("(")) {
            idx++;
        }
        return idx;
    }

    private static int skipCtes(List<Token> sig, int withIdx) {
        int i = withIdx + 1;
        if (i < sig.size() && sig.get(i).isWord("RECURSIVE")) {
            i++;
        }
        while (i < sig.size()) {
            // CTE name
            if (!sig.get(i).isIdentifierLike()) {
                return i;
            }
            i++;
            // Optional column list (...)
            if (i < sig.size() && sig.get(i).isPunct("(")) {
                int close = findMatchingClose(sig, i, "(", ")");
                if (close < 0) {
                    return sig.size();
                }
                i = close + 1;
            }
            // AS
            if (i >= sig.size() || !sig.get(i).isWord("AS")) {
                return i;
            }
            i++;
            // Optional [NOT] MATERIALIZED
            if (i < sig.size() && sig.get(i).isWord("NOT")) {
                i++;
            }
            if (i < sig.size() && sig.get(i).isWord("MATERIALIZED")) {
                i++;
            }
            // CTE body (...)
            if (i >= sig.size() || !sig.get(i).isPunct("(")) {
                return i;
            }
            int closeBody = findMatchingClose(sig, i, "(", ")");
            if (closeBody < 0) {
                return sig.size();
            }
            i = closeBody + 1;
            if (i < sig.size() && sig.get(i).isPunct(",")) {
                i++;
            } else {
                return i;
            }
        }
        return i;
    }

    private static String mapKeywordToOperation(Token tok) {
        if (tok.type() != TokenType.WORD) {
            return "OTHER";
        }
        return switch (tok.text().toUpperCase(Locale.ROOT)) {
            case "SELECT" -> "SELECT";
            case "INSERT" -> "INSERT";
            case "UPDATE" -> "UPDATE";
            case "DELETE" -> "DELETE";
            case "CREATE", "ALTER", "DROP", "TRUNCATE" -> "DDL";
            default -> "OTHER";
        };
    }

    private static String extractInsertTable(List<Token> sig, int start) {
        for (int i = start; i < sig.size(); i++) {
            if (sig.get(i).isWord("INTO")) {
                int next = i + 1;
                while (next < sig.size() && (sig.get(next).isWord("ONLY") || sig.get(next).isWord("OR"))) {
                    next++;
                }
                String name = readQualifiedIdentifier(sig, next);
                if (name != null) {
                    return name;
                }
            }
        }
        return null;
    }

    private static String extractUpdateTable(List<Token> sig, int start) {
        for (int i = start; i < sig.size(); i++) {
            if (sig.get(i).isWord("UPDATE")) {
                int next = i + 1;
                while (next < sig.size() && isUpdateModifier(sig.get(next))) {
                    next++;
                }
                return readQualifiedIdentifier(sig, next);
            }
        }
        return null;
    }

    private static boolean isUpdateModifier(Token tok) {
        if (tok.type() != TokenType.WORD) {
            return false;
        }
        return switch (tok.text().toUpperCase(Locale.ROOT)) {
            case "ONLY", "LOW_PRIORITY", "IGNORE", "OR", "ABORT", "FAIL", "REPLACE", "ROLLBACK" -> true;
            default -> false;
        };
    }

    private static String extractDeleteTable(List<Token> sig, int start) {
        for (int i = start; i < sig.size(); i++) {
            if (sig.get(i).isWord("DELETE")) {
                int next = i + 1;
                while (next < sig.size() && (sig.get(next).isWord("LOW_PRIORITY")
                        || sig.get(next).isWord("QUICK")
                        || sig.get(next).isWord("IGNORE"))) {
                    next++;
                }
                if (next < sig.size() && sig.get(next).isWord("FROM")) {
                    next++;
                }
                if (next < sig.size() && sig.get(next).isWord("ONLY")) {
                    next++;
                }
                if (next < sig.size() && sig.get(next).isIdentifierLike()) {
                    return readQualifiedIdentifier(sig, next);
                }
                return null;
            }
        }
        return null;
    }

    private static String extractFromTable(List<Token> sig, int start) {
        int i = Math.max(0, start);
        while (i < sig.size()) {
            Token tok = sig.get(i);
            if (tok.type() == TokenType.WORD
                    && FROM_FUNC_KEYWORDS.contains(tok.text().toUpperCase(Locale.ROOT))
                    && i + 1 < sig.size()
                    && sig.get(i + 1).isPunct("(")) {
                int close = findMatchingClose(sig, i + 1, "(", ")");
                if (close < 0) {
                    return null;
                }
                i = close + 1;
                continue;
            }
            if (tok.isWord("FROM")) {
                int next = i + 1;
                if (next < sig.size() && sig.get(next).isWord("ONLY")) {
                    next++;
                }
                if (next < sig.size() && sig.get(next).isPunct("(")) {
                    // Subquery in FROM clause: continue scanning inside it
                    i = next + 1;
                    continue;
                }
                String table = readQualifiedIdentifier(sig, next);
                if (table != null) {
                    return table;
                }
            }
            i++;
        }
        return null;
    }

    private static String readQualifiedIdentifier(List<Token> sig, int start) {
        if (start >= sig.size() || !sig.get(start).isIdentifierLike()) {
            return null;
        }
        int i = start;
        String last = sig.get(i).text();
        while (i + 2 < sig.size()
                && sig.get(i + 1).isPunct(".")
                && sig.get(i + 2).isIdentifierLike()) {
            i += 2;
            last = sig.get(i).text();
        }
        return cleanIdentifier(last);
    }

    private static List<NormToken> collapseVariableLists(List<NormToken> tokens) {
        List<NormToken> out = new ArrayList<>(tokens.size());
        int i = 0;
        while (i < tokens.size()) {
            NormToken cur = tokens.get(i);

            // Collapse IN (?, ?, ...), IN (?::type, ...), IN ((?, ?), (?, ?)) -> IN (?)
            if (cur.isWord("IN") && i + 1 < tokens.size() && tokens.get(i + 1).isPunct("(")) {
                int close = findMatchingNormClose(tokens, i + 1, "(", ")");
                if (close > i + 1 && isParamOrTupleList(tokens, i + 2, close)) {
                    out.add(cur);
                    out.add(NormToken.of(TokenType.PUNCT, "("));
                    out.add(NormToken.placeholder());
                    out.add(NormToken.of(TokenType.PUNCT, ")"));
                    i = close + 1;
                    continue;
                }
            }

            // Collapse ARRAY[?, ?, ...] (e.g. ANY(ARRAY[?, ?])) -> ARRAY[?]
            if (cur.isWord("ARRAY") && i + 1 < tokens.size() && tokens.get(i + 1).isPunct("[")) {
                int close = findMatchingNormClose(tokens, i + 1, "[", "]");
                if (close > i + 1 && isParamList(tokens, i + 2, close, false)) {
                    out.add(cur);
                    out.add(NormToken.of(TokenType.PUNCT, "["));
                    out.add(NormToken.placeholder());
                    out.add(NormToken.of(TokenType.PUNCT, "]"));
                    i = close + 1;
                    continue;
                }
            }

            // Collapse multi-row VALUES (?, ?), (?, ?), ... -> VALUES (?, ?)
            if (cur.isWord("VALUES") && i + 1 < tokens.size() && tokens.get(i + 1).isPunct("(")) {
                int firstOpen = i + 1;
                int firstClose = findMatchingNormClose(tokens, firstOpen, "(", ")");
                if (firstClose > firstOpen && isParamList(tokens, firstOpen + 1, firstClose, true)) {
                    int endIdx = firstClose;
                    int scan = firstClose + 1;
                    int tupleCount = 1;
                    while (scan < tokens.size() && tokens.get(scan).isPunct(",")) {
                        int nextOpen = scan + 1;
                        if (nextOpen >= tokens.size() || !tokens.get(nextOpen).isPunct("(")) {
                            break;
                        }
                        int nextClose = findMatchingNormClose(tokens, nextOpen, "(", ")");
                        if (nextClose <= nextOpen || !isParamList(tokens, nextOpen + 1, nextClose, true)) {
                            break;
                        }
                        tupleCount++;
                        endIdx = nextClose;
                        scan = nextClose + 1;
                    }
                    if (tupleCount >= 2) {
                        out.add(cur);
                        for (int k = firstOpen; k <= firstClose; k++) {
                            out.add(tokens.get(k));
                        }
                        i = endIdx + 1;
                        continue;
                    }
                }
            }

            out.add(cur);
            i++;
        }
        return out;
    }

    private static int findMatchingNormClose(List<NormToken> tokens, int openIdx, String open, String close) {
        int depth = 0;
        for (int i = openIdx; i < tokens.size(); i++) {
            NormToken tok = tokens.get(i);
            if (tok.isPunct(open)) {
                depth++;
            } else if (tok.isPunct(close)) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static boolean isParamOrTupleList(List<NormToken> tokens, int from, int to) {
        if (from >= to) {
            return false;
        }
        int i = from;
        boolean sawItem = false;
        while (i < to) {
            if (tokens.get(i).isPunct("(")) {
                int closeTuple = findMatchingNormClose(tokens, i, "(", ")");
                if (closeTuple < 0 || closeTuple >= to) {
                    return false;
                }
                if (!isParamList(tokens, i + 1, closeTuple, false)) {
                    return false;
                }
                i = closeTuple + 1;
            } else {
                int next = consumeParamWithOptionalCast(tokens, i, to, false);
                if (next < 0) {
                    return false;
                }
                i = next;
            }
            sawItem = true;
            if (i < to) {
                if (!tokens.get(i).isPunct(",")) {
                    return false;
                }
                i++;
                if (i >= to) {
                    return false;
                }
            }
        }
        return sawItem;
    }

    private static boolean isParamList(List<NormToken> tokens, int from, int to, boolean allowNullDefault) {
        if (from >= to) {
            return false;
        }
        int i = from;
        boolean sawItem = false;
        while (i < to) {
            int next = consumeParamWithOptionalCast(tokens, i, to, allowNullDefault);
            if (next < 0) {
                return false;
            }
            i = next;
            sawItem = true;
            if (i < to) {
                if (!tokens.get(i).isPunct(",")) {
                    return false;
                }
                i++;
                if (i >= to) {
                    return false;
                }
            }
        }
        return sawItem;
    }

    private static int consumeParamWithOptionalCast(List<NormToken> tokens, int idx, int limit, boolean allowNullDefault) {
        if (idx >= limit) {
            return -1;
        }
        NormToken tok = tokens.get(idx);
        boolean valid = tok.param
                || (allowNullDefault && (tok.isWord("NULL") || tok.isWord("DEFAULT")));
        if (!valid) {
            return -1;
        }
        int i = idx + 1;
        // Skip optional PostgreSQL casts: ::type, ::schema.type, ::type[]
        while (i < limit && tokens.get(i).isOperator("::")) {
            i++;
            if (i >= limit || (tokens.get(i).type != TokenType.WORD && tokens.get(i).type != TokenType.IDENTIFIER)) {
                return -1;
            }
            i++;
            while (i + 1 < limit && tokens.get(i).isPunct(".")
                    && (tokens.get(i + 1).type == TokenType.WORD || tokens.get(i + 1).type == TokenType.IDENTIFIER)) {
                i += 2;
            }
            if (i + 1 < limit && tokens.get(i).isPunct("[") && tokens.get(i + 1).isPunct("]")) {
                i += 2;
            }
        }
        return i;
    }

    private static String formatTokens(List<NormToken> tokens) {
        StringBuilder out = new StringBuilder(tokens.size() * 4);
        NormToken prev = null;
        for (NormToken cur : tokens) {
            if (prev != null && needsSpace(prev, cur)) {
                out.append(' ');
            }
            out.append(cur.text);
            prev = cur;
        }
        return out.toString();
    }

    private static boolean needsSpace(NormToken prev, NormToken cur) {
        if (cur.isPunct(",") || cur.isPunct(";") || cur.isPunct(")")
                || cur.isPunct("]") || cur.isPunct(".") || cur.isOperator("::")) {
            return false;
        }
        if (prev.isPunct("(") || prev.isPunct("[") || prev.isPunct(".") || prev.isOperator("::")) {
            return false;
        }
        if (cur.isPunct("[") && prev.isWord("ARRAY")) {
            return false;
        }
        if (cur.isPunct("(") && prev.type == TokenType.WORD
                && !SPACE_BEFORE_PAREN_KEYWORDS.contains(prev.text.toUpperCase(Locale.ROOT))) {
            return false;
        }
        return true;
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isHexDigit(char c) {
        return isAsciiDigit(c) || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    private static boolean isWordStart(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_';
    }

    private static boolean isWordPart(char c) {
        return isWordStart(c) || isAsciiDigit(c) || c == '$';
    }

    private record NormToken(TokenType type, String text, boolean param) {
        static NormToken placeholder() {
            return new NormToken(TokenType.PLACEHOLDER, "?", true);
        }

        static NormToken of(TokenType type, String text) {
            return new NormToken(type, text, false);
        }

        boolean isWord(String kw) {
            return type == TokenType.WORD && text.equalsIgnoreCase(kw);
        }

        boolean isPunct(String sym) {
            return type == TokenType.PUNCT && text.equals(sym);
        }

        boolean isOperator(String sym) {
            return type == TokenType.OPERATOR && text.equals(sym);
        }
    }
}
