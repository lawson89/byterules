package io.byterules.bootstrap.helpers;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Stateless, null-tolerant JDBC and SQL inspection helpers shared between JEXL rules ({@code sql.*})
 * and Java handlers.
 */
public final class JdbcHelpers {

    public static final JdbcHelpers INSTANCE = new JdbcHelpers();

    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("--[^\\r\\n]*");
    private static final Pattern WHITESPACE_COLLAPSE = Pattern.compile("\\s+");
    private static final Pattern WRITE_VERB = Pattern.compile(
            "^(?:insert|update|delete|drop|alter|truncate|merge|create)(?:\\b|$)");
    private static final Pattern COMMENT_TERMINATOR_PATTERN = Pattern.compile("';\\s*(?:--|/\\*)");
    private static final Pattern INJECTION_PATTERN = Pattern.compile(
            "(?i)(?:\\bunion\\s+(?:all\\s+)?select\\b"
                    + "|\\bor\\s+1\\s*=\\s*1\\b"
                    + "|\\bor\\s+'1'\\s*=\\s*'1'"
                    + "|;\\s*drop\\s+table\\b"
                    + "|\\bxp_cmdshell\\b"
                    + "|\\bwaitfor\\s+delay\\b)");

    private JdbcHelpers() {
    }

    public static String extractSql(Object self, Object[] args) {
        if (args != null && args.length > 0 && args[0] != null) {
            return String.valueOf(args[0]);
        }
        if (self instanceof PreparedStatement) {
            return String.valueOf(self);
        }
        return null;
    }

    public static boolean isWriteQuery(Object sql) {
        if (sql == null) {
            return false;
        }
        String normalized = stripComments(String.valueOf(sql)).trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return false;
        }
        return WRITE_VERB.matcher(normalized).find();
    }

    public static boolean hasInjectionPattern(Object sql) {
        if (sql == null) {
            return false;
        }
        String raw = String.valueOf(sql);
        if (COMMENT_TERMINATOR_PATTERN.matcher(raw).find()) {
            return true;
        }
        String stripped = stripComments(raw);
        String collapsed = WHITESPACE_COLLAPSE.matcher(stripped).replaceAll(" ");
        return INJECTION_PATTERN.matcher(collapsed).find();
    }
    public static boolean isPrepared(Object self) {
        return self instanceof PreparedStatement;
    }

    public static String schema(Object connection) {
        if (!(connection instanceof Connection)) {
            return null;
        }
        try {
            return ((Connection) connection).getSchema();
        } catch (SQLException | AbstractMethodError ignored) {
            return null;
        }
    }

    public static String catalog(Object connection) {
        if (!(connection instanceof Connection)) {
            return null;
        }
        try {
            return ((Connection) connection).getCatalog();
        } catch (SQLException | AbstractMethodError ignored) {
            return null;
        }
    }

    private static String stripComments(String sql) {
        String withoutBlocks = BLOCK_COMMENT.matcher(sql).replaceAll(" ");
        return LINE_COMMENT.matcher(withoutBlocks).replaceAll(" ");
    }
}
