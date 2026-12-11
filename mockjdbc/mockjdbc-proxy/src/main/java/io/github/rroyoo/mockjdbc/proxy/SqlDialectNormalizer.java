package io.github.rroyoo.mockjdbc.proxy;

final class SqlDialectNormalizer {

    private SqlDialectNormalizer() {}

    static String normalizeBindMarkers(String sql, SqlDialect dialect) {
        if (sql == null || dialect == null || !dialect.requiresBindMarkerNormalization()) {
            return sql;
        }

        var normalized = new StringBuilder(sql.length());
        var state = new BindMarkerState();

        for (var index = 0; index < sql.length(); index++) {
            index = appendCurrentCharacter(sql, normalized, index, state, dialect);
        }

        return normalized.toString();
    }

    private static int appendCurrentCharacter(
            String sql,
            StringBuilder normalized,
            int index,
            BindMarkerState state,
            SqlDialect dialect) {
        var current = sql.charAt(index);
        if (state.quote != '\0') {
            var quoted = appendQuotedCharacter(sql, normalized, index, state.quote);
            state.quote = quoted.quote();
            return quoted.index();
        }
        if (state.inComment()) {
            return appendCommentCharacter(sql, normalized, index, state);
        }
        if (isOpeningQuote(current)) {
            state.quote = current == '[' ? ']' : current;
            normalized.append(current);
            return index;
        }
        if (isCommentStart(sql, index)) {
            return appendCommentStart(sql, normalized, index, state);
        }
        return appendBindMarkerOrCharacter(sql, normalized, index, dialect);
    }

    private static int appendCommentCharacter(
            String sql, StringBuilder normalized, int index, BindMarkerState state) {
        var current = sql.charAt(index);
        if (state.lineComment) {
            normalized.append(current);
            if (current == '\n' || current == '\r') {
                state.lineComment = false;
            }
        } else if (startsWith(sql, index, "/*")) {
            normalized.append("/*");
            index++;
            state.blockCommentDepth++;
        } else if (startsWith(sql, index, "*/")) {
            normalized.append("*/");
            index++;
            state.blockCommentDepth--;
        } else {
            normalized.append(current);
        }
        return index;
    }

    private static boolean isCommentStart(String sql, int index) {
        return startsWith(sql, index, "--") || startsWith(sql, index, "/*");
    }

    private static int appendCommentStart(
            String sql, StringBuilder normalized, int index, BindMarkerState state) {
        if (startsWith(sql, index, "--")) {
            normalized.append("--");
            state.lineComment = true;
        } else {
            normalized.append("/*");
            state.blockCommentDepth = 1;
        }
        return index + 1;
    }

    private static int appendBindMarkerOrCharacter(
            String sql, StringBuilder normalized, int index, SqlDialect dialect) {
        var current = sql.charAt(index);
        if (dialect == SqlDialect.POSTGRESQL && current == '$') {
            var dollarQuoteEnd = appendDollarQuotedLiteral(sql, normalized, index);
            if (dollarQuoteEnd >= index) {
                return dollarQuoteEnd;
            }
            if (isPostgresParameter(sql, index)) {
                normalized.append('?');
                return skipPostgresParameter(sql, index);
            }
        }
        if (dialect == SqlDialect.ORACLE && isOracleParameter(sql, index)) {
            normalized.append('?');
            return skipOracleParameter(sql, index);
        }
        normalized.append(current);
        return index;
    }

    private static int appendDollarQuotedLiteral(String sql, StringBuilder normalized, int index) {
        var dollarQuote = dollarQuoteDelimiter(sql, index);
        var closingQuote =
                dollarQuote == null ? -1 : sql.indexOf(dollarQuote, index + dollarQuote.length());
        if (closingQuote < 0) {
            return -1;
        }

        var end = closingQuote + dollarQuote.length();
        normalized.append(sql, index, end);
        return end - 1;
    }

    private static boolean isOracleParameter(String sql, int index) {
        if (sql.charAt(index) != ':' || index + 1 >= sql.length()) {
            return false;
        }
        if ((index > 0 && sql.charAt(index - 1) == ':')
                || sql.charAt(index + 1) == ':'
                || !isIdentifierStart(sql.charAt(index + 1))) {
            return false;
        }
        return index == 0 || !isIdentifierPart(sql.charAt(index - 1));
    }

    private static int skipOracleParameter(String sql, int index) {
        var next = index + 1;
        while (next < sql.length() && isIdentifierPart(sql.charAt(next))) {
            next++;
        }
        return next - 1;
    }

    private static boolean isPostgresParameter(String sql, int index) {
        return index + 1 < sql.length()
                && Character.isDigit(sql.charAt(index + 1))
                && (index == 0 || !isIdentifierPart(sql.charAt(index - 1)));
    }

    private static int skipPostgresParameter(String sql, int index) {
        var next = index + 1;
        while (next < sql.length() && Character.isDigit(sql.charAt(next))) {
            next++;
        }
        return next - 1;
    }

    private static boolean isIdentifierStart(char value) {
        return Character.isLetterOrDigit(value) || value == '_';
    }

    private static boolean isIdentifierPart(char value) {
        return Character.isLetterOrDigit(value) || value == '_' || value == '$' || value == '#';
    }

    private static String dollarQuoteDelimiter(String sql, int index) {
        if (sql.charAt(index) != '$') {
            return null;
        }

        var tagEnd = sql.indexOf('$', index + 1);
        if (tagEnd < 0) {
            return null;
        }

        var tag = sql.substring(index + 1, tagEnd);
        if (!tag.isEmpty()) {
            if (!Character.isLetter(tag.charAt(0)) && tag.charAt(0) != '_') {
                return null;
            }
            for (var tagIndex = 1; tagIndex < tag.length(); tagIndex++) {
                var character = tag.charAt(tagIndex);
                if (!Character.isLetterOrDigit(character) && character != '_') {
                    return null;
                }
            }
        }

        return sql.substring(index, tagEnd + 1);
    }

    private static boolean startsWith(String value, int index, String prefix) {
        return index + prefix.length() <= value.length()
                && value.regionMatches(index, prefix, 0, prefix.length());
    }

    private static QuoteState appendQuotedCharacter(
            String sql, StringBuilder normalized, int index, char quote) {
        var current = sql.charAt(index);
        normalized.append(current);

        if (current == '\\' && quote != ']') {
            if (index + 1 < sql.length()) {
                normalized.append(sql.charAt(++index));
            }
        } else if (isClosingQuote(current, quote)) {
            if (index + 1 < sql.length() && sql.charAt(index + 1) == current) {
                normalized.append(sql.charAt(++index));
            } else {
                quote = '\0';
            }
        }

        return new QuoteState(index, quote);
    }

    private static boolean isOpeningQuote(char value) {
        return value == '\'' || value == '"' || value == '`' || value == '[';
    }

    private static boolean isClosingQuote(char value, char quote) {
        return value == quote;
    }

    private static final class BindMarkerState {
        private char quote = '\0';
        private boolean lineComment;
        private int blockCommentDepth;

        private boolean inComment() {
            return lineComment || blockCommentDepth > 0;
        }
    }

    private record QuoteState(int index, char quote) {}
}
