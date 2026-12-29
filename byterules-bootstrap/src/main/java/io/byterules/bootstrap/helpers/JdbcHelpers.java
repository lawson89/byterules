package io.byterules.bootstrap.helpers;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Stateless, null-tolerant JDBC and SQL inspection helpers shared between JEXL rules ({@code sql.*})
 * and Java handlers.
 *
 * <p>Uses interface-name checks and reflection instead of direct {@code java.sql.*} imports so this
 * class works safely when {@code byterules-bootstrap} is appended to the bootstrap classloader on
 * Java 9+ (where {@code java.sql} lives on the platform classloader rather than {@code java.base}).
 */
public final class JdbcHelpers {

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

    public static String extractSql(Object self, Object[] args) {
        if (args != null && args.length > 0 && args[0] != null) {
            return String.valueOf(args[0]);
        }
        if (isPrepared(self)) {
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
        if (self == null) {
            return false;
        }
        return isInstanceOfNamedType(self.getClass(), PREPARED_STATEMENT_CLASS);
    }

    public static String schema(Object connection) {
        return invokeConnectionStringMethod(connection, "getSchema");
    }

    public static String catalog(Object connection) {
        return invokeConnectionStringMethod(connection, "getCatalog");
    }

    private static String invokeConnectionStringMethod(Object connection, String methodName) {
        if (connection == null || !isInstanceOfNamedType(connection.getClass(), CONNECTION_CLASS)) {
            return null;
        }
        Method method = findPublicNoArgMethod(connection.getClass(), methodName);
        if (method == null) {
            return null;
        }
        try {
            Object value = method.invoke(connection);
            if (value instanceof String) {
                return (String) value;
            }
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isInstanceOfNamedType(Class<?> type, String targetName) {
        if (type == null) {
            return false;
        }
        if (targetName.equals(type.getName())) {
            return true;
        }
        Class<?>[] interfaces = type.getInterfaces();
        for (int i = 0; i < interfaces.length; i++) {
            if (isInstanceOfNamedType(interfaces[i], targetName)) {
                return true;
            }
        }
        return isInstanceOfNamedType(type.getSuperclass(), targetName);
    }

    private static Method findPublicNoArgMethod(Class<?> type, String methodName) {
        if (type == null) {
            return null;
        }
        if (Modifier.isPublic(type.getModifiers())) {
            try {
                Method method = type.getMethod(methodName);
                if (Modifier.isPublic(method.getModifiers())) {
                    return method;
                }
            } catch (NoSuchMethodException ignored) {
                // Fall through to supertype/interface search.
            }
        }
        Method fromSuper = findPublicNoArgMethod(type.getSuperclass(), methodName);
        if (fromSuper != null) {
            return fromSuper;
        }
        Class<?>[] interfaces = type.getInterfaces();
        for (int i = 0; i < interfaces.length; i++) {
            Method fromInterface = findPublicNoArgMethod(interfaces[i], methodName);
            if (fromInterface != null) {
                return fromInterface;
            }
        }
        return null;
    }

    private static String stripComments(String sql) {
        String withoutBlocks = BLOCK_COMMENT.matcher(sql).replaceAll(" ");
        return LINE_COMMENT.matcher(withoutBlocks).replaceAll(" ");
    }
}
