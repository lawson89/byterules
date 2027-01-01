package io.byterules.bootstrap.helpers;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Stateless, null-tolerant JDBC and SQL inspection helpers shared between JEXL rules ({@code sql.*})
 * and Java handlers.
 *
 * <p>Uses interface-name checks and reflection instead of direct {@code java.sql.*} imports to avoid
 * compile-time driver coupling and allow safe inspection across classloader boundaries.
 */
public final class JdbcHelpers {

    /** Singleton instance exposed to JEXL rules as {@code sql}. */
    public static final JdbcHelpers INSTANCE = new JdbcHelpers();

    private static final String PREPARED_STATEMENT_CLASS = "java.sql.PreparedStatement";
    private static final String CONNECTION_CLASS = "java.sql.Connection";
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

    /**
     * Extracts SQL text from the first invocation argument or from a prepared statement target's
     * {@code toString()} representation.
     *
     * @param self the invoked target object (may be {@code null})
     * @param args the invocation arguments (may be {@code null})
     * @return the extracted SQL string, or {@code null} if unavailable
     */
    public static String extractSql(Object self, Object[] args) {
        if (args != null && args.length > 0 && args[0] != null) {
            return String.valueOf(args[0]);
        }
        if (isPrepared(self)) {
            return String.valueOf(self);
        }
        return null;
    }

    /**
     * Returns {@code true} if the SQL text begins with a write or DDL verb after stripping SQL
     * block and line comments.
     *
     * @param sql the SQL object or string to inspect (may be {@code null})
     * @return {@code true} for {@code INSERT}, {@code UPDATE}, {@code DELETE}, {@code DROP},
     *     {@code ALTER}, {@code TRUNCATE}, {@code MERGE}, or {@code CREATE} statements
     */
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

    /**
     * Checks whether the SQL text contains common SQL injection signature patterns.
     *
     * @param sql the SQL object or string to inspect (may be {@code null})
     * @return {@code true} if a suspicious injection pattern is detected
     */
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

    /**
     * Returns {@code true} if {@code self} implements {@code java.sql.PreparedStatement}.
     *
     * @param self the target object to check (may be {@code null})
     * @return {@code true} if {@code self} is a prepared statement
     */
    public static boolean isPrepared(Object self) {
        if (self == null) {
            return false;
        }
        return ReflectHelpers.hasSupertype(self.getClass(), PREPARED_STATEMENT_CLASS);
    }

    /**
     * Reflectively invokes {@code getSchema()} on a {@code java.sql.Connection} without importing
     * {@code java.sql}.
     *
     * @param connection the connection object (may be {@code null})
     * @return the schema name, or {@code null} if unavailable
     */
    public static String schema(Object connection) {
        return invokeConnectionStringMethod(connection, "getSchema");
    }

    /**
     * Reflectively invokes {@code getCatalog()} on a {@code java.sql.Connection} without importing
     * {@code java.sql}.
     *
     * @param connection the connection object (may be {@code null})
     * @return the catalog name, or {@code null} if unavailable
     */
    public static String catalog(Object connection) {
        return invokeConnectionStringMethod(connection, "getCatalog");
    }

    private static String invokeConnectionStringMethod(Object connection, String methodName) {
        if (connection == null || !ReflectHelpers.hasSupertype(connection.getClass(), CONNECTION_CLASS)) {
            return null;
        }
        Object value = ReflectHelpers.invokePublicNoArg(connection, methodName);
        if (value instanceof String) {
            return (String) value;
        }
        return null;
    }

    private static String stripComments(String sql) {
        String withoutBlocks = BLOCK_COMMENT.matcher(sql).replaceAll(" ");
        return LINE_COMMENT.matcher(withoutBlocks).replaceAll(" ");
    }
}
