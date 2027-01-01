package io.byterules.bundles.springboot4jdbc;

import io.byterules.bootstrap.RuleContext;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Shared, weak-keyed, GC-safe cache mapping JDBC Statement instances to their
 * prepared SQL templates. Stored in RuleContext.global() using JDK-only types
 * so hot-reloading the bundle does not leak a BundleClassLoader.
 */
public final class JdbcSqlCache {

    public static final String GLOBAL_CACHE_KEY = "io.byterules.bundles.spring-boot-4-jdbc-audit.sqlCache";

    private JdbcSqlCache() {
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, String> cache() {
        RuleContext.GlobalContext global = RuleContext.global();
        Object existing = global.get(GLOBAL_CACHE_KEY);
        if (existing instanceof Map) {
            return (Map<Object, String>) existing;
        }
        Map<Object, String> created = Collections.synchronizedMap(new WeakHashMap<Object, String>());
        Object raced = global.putIfAbsent(GLOBAL_CACHE_KEY, created);
        if (raced instanceof Map) {
            return (Map<Object, String>) raced;
        }
        return created;
    }

    public static void put(Object statement, String sql) {
        if (statement == null || sql == null) {
            return;
        }
        String trimmed = sql.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        try {
            cache().put(statement, trimmed);
        } catch (RuntimeException ignored) {
            // Best-effort cache; never break application execution.
        }
    }

    public static String get(Object statement) {
        if (statement == null) {
            return null;
        }
        try {
            Object value = cache().get(statement);
            if (value instanceof String) {
                return (String) value;
            }
            return null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public static void clear() {
        try {
            Map<Object, String> existing = cache();
            existing.clear();
        } catch (RuntimeException ignored) {
            // Best-effort cleanup.
        }
    }

    public static String extractOperationName(String signature, String fallback) {
        if (signature == null) {
            return fallback;
        }
        String work = signature;
        int parenIndex = work.indexOf('(');
        if (parenIndex >= 0) {
            work = work.substring(0, parenIndex);
        }
        int hashIndex = work.lastIndexOf('#');
        int dotIndex = work.lastIndexOf('.');
        int sepIndex = hashIndex;
        if (dotIndex > sepIndex) {
            sepIndex = dotIndex;
        }
        if (sepIndex >= 0 && sepIndex + 1 < work.length()) {
            return work.substring(sepIndex + 1);
        }
        if (work.isEmpty()) {
            return fallback;
        }
        return work;
    }

    public static String formatSingleLineSql(String sql, int maxLength) {
        if (sql == null) {
            return "";
        }
        int initialCapacity = sql.length();
        if (maxLength > 0 && maxLength < initialCapacity) {
            initialCapacity = maxLength;
        }
        StringBuilder sb = new StringBuilder(initialCapacity);
        boolean lastWasSpace = false;
        int limit = maxLength;
        boolean truncated = false;
        for (int i = 0; i < sql.length(); i++) {
            char ch = sql.charAt(i);
            boolean isWs = ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t';
            if (isWs) {
                if (sb.length() > 0 && !lastWasSpace) {
                    if (limit > 0 && sb.length() >= limit) {
                        truncated = true;
                        break;
                    }
                    sb.append(' ');
                    lastWasSpace = true;
                }
            } else {
                if (limit > 0 && sb.length() >= limit) {
                    truncated = true;
                    break;
                }
                sb.append(ch);
                lastWasSpace = false;
            }
        }
        int len = sb.length();
        if (len > 0 && sb.charAt(len - 1) == ' ') {
            sb.setLength(len - 1);
        }
        if (truncated) {
            if (limit > 3 && sb.length() + 3 > limit) {
                sb.setLength(limit - 3);
            }
            sb.append("...");
        }
        return sb.toString();
    }

    /**
     * Reads a non-negative reentrancy depth integer from the active RuleContext.
     */
    public static int readDepth(RuleContext rc, String depthKey) {
        Object value = rc.get(depthKey);
        if (value instanceof Integer) {
            return ((Integer) value).intValue();
        }
        return 0;
    }

    /**
     * Reads a String attribute from the active RuleContext, returning null if absent or non-String.
     */
    public static String readStringAttr(RuleContext rc, String key) {
        Object value = rc.get(key);
        if (value instanceof String) {
            return (String) value;
        }
        return null;
    }

    /**
     * Appends {@code " key=value"} to the buffer when {@code value} is non-null and non-blank.
     */
    public static void appendIfNonBlank(StringBuilder sb, String key, String value) {
        if (value != null && !value.trim().isEmpty()) {
            sb.append(' ').append(key).append('=').append(value.trim());
        }
    }
}
