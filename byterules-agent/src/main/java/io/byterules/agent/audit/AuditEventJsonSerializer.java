package io.byterules.agent.audit;

import io.byterules.bootstrap.AuditEvent;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Dependency-free compact UTF-8 JSON serializer for {@link AuditEvent} envelopes sent over
 * loopback UDP. Enforces a configurable maximum datagram byte budget without splitting UTF-16
 * surrogate pairs or JSON escape sequences.
 */
public final class AuditEventJsonSerializer {

    /** Envelope schema version emitted in serialized JSON objects. */
    public static final int SCHEMA_VERSION = 1;

    /** Default maximum serialized UTF-8 datagram size in bytes. */
    public static final int DEFAULT_MAX_BYTES = 8192;

    /** Minimum supported maximum datagram size in bytes. */
    public static final int MIN_MAX_BYTES = 256;

    private static final String ELLIPSIS = "...";
    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    private AuditEventJsonSerializer() {
    }

    /**
     * Serializes an {@link AuditEvent} into a compact UTF-8 JSON payload bounded by
     * {@link #DEFAULT_MAX_BYTES}.
     *
     * @param event the event to serialize
     * @param pid the emitting process ID (may be {@code null})
     * @param appName the emitting application name (may be {@code null})
     * @return the compact UTF-8 JSON bytes
     */
    public static byte[] serialize(AuditEvent event, Long pid, String appName) {
        return serialize(event, pid, appName, DEFAULT_MAX_BYTES);
    }

    /**
     * Serializes an {@link AuditEvent} into a compact UTF-8 JSON payload bounded by {@code maxBytes}.
     *
     * <p>When the full JSON exceeds {@code maxBytes}, sets {@code truncated=true} and progressively
     * truncates {@code message}, {@code signature}, {@code user}, and {@code appName} without
     * splitting UTF-16 surrogate pairs or JSON escape sequences.
     *
     * @param event the event to serialize
     * @param pid the emitting process ID (may be {@code null})
     * @param appName the emitting application name (may be {@code null})
     * @param maxBytes maximum allowed UTF-8 payload size (must be at least {@link #MIN_MAX_BYTES})
     * @return the compact UTF-8 JSON bytes
     * @throws IllegalArgumentException if {@code event} is {@code null} or {@code maxBytes} is below
     *     {@link #MIN_MAX_BYTES}
     */
    public static byte[] serialize(AuditEvent event, Long pid, String appName, int maxBytes) {
        if (event == null) {
            throw new IllegalArgumentException("AuditEvent must not be null");
        }
        if (maxBytes < MIN_MAX_BYTES) {
            throw new IllegalArgumentException(
                    "maxBytes must be at least " + MIN_MAX_BYTES + ", got: " + maxBytes);
        }

        Envelope env = new Envelope(
                pid,
                appName,
                event.getTimestamp().toString(),
                event.getBundleId(),
                event.getRuleId(),
                event.getQualifiedRuleId(),
                event.getAction(),
                event.getUser(),
                event.getSignature(),
                event.getMessage(),
                false);

        byte[] full = encode(env);
        if (full.length <= maxBytes) {
            return full;
        }

        env.truncated = true;

        byte[] attempt = fitAndEncode(env, () -> env.message, v -> env.message = v, maxBytes);
        if (attempt != null) {
            return attempt;
        }
        attempt = fitAndEncode(env, () -> env.signature, v -> env.signature = v, maxBytes);
        if (attempt != null) {
            return attempt;
        }
        attempt = fitAndEncode(env, () -> env.user, v -> env.user = v, maxBytes);
        if (attempt != null) {
            return attempt;
        }
        attempt = fitAndEncode(env, () -> env.appName, v -> env.appName = v, maxBytes);
        if (attempt != null) {
            return attempt;
        }

        // Last-resort fallback if bundleId/ruleId/qualifiedRuleId themselves exceed maxBytes
        env.bundleId = null;
        env.ruleId = null;
        env.qualifiedRuleId = null;
        return encode(env);
    }

    private static byte[] fitAndEncode(
            Envelope env,
            Supplier<String> getter,
            Consumer<String> setter,
            int maxBytes) {
        fitField(env, getter, setter, maxBytes);
        byte[] attempt = encode(env);
        if (attempt.length <= maxBytes) {
            return attempt;
        }
        return null;
    }

    private static void fitField(
            Envelope env,
            Supplier<String> getter,
            Consumer<String> setter,
            int maxBytes) {
        String value = getter.get();
        if (value == null || value.isEmpty()) {
            return;
        }
        setter.accept("");
        int baseLen = encode(env).length;
        int budget = maxBytes - baseLen;
        if (budget <= 0) {
            setter.accept("");
        } else {
            setter.accept(truncateStringToJsonUtf8Budget(value, budget));
        }
    }

    private static String truncateStringToJsonUtf8Budget(String value, int maxJsonContentBytes) {
        int totalBytes = 0;
        int prefixBudget = maxJsonContentBytes - ELLIPSIS.length();
        int prefixEnd = 0;
        int i = 0;
        int len = value.length();
        while (i < len) {
            char ch = value.charAt(i);
            int charStep = 1;
            int cost;
            if (ch == '"' || ch == '\\' || ch == '\b' || ch == '\f'
                    || ch == '\n' || ch == '\r' || ch == '\t') {
                cost = 2;
            } else if (ch < 0x20) {
                cost = 6;
            } else if (ch < 0x80) {
                cost = 1;
            } else if (ch < 0x800) {
                cost = 2;
            } else if (Character.isHighSurrogate(ch)
                    && i + 1 < len
                    && Character.isLowSurrogate(value.charAt(i + 1))) {
                cost = 4;
                charStep = 2;
            } else if (Character.isSurrogate(ch)) {
                cost = 1;
            } else {
                cost = 3;
            }
            totalBytes += cost;
            if (totalBytes <= prefixBudget) {
                prefixEnd = i + charStep;
            }
            i += charStep;
        }
        if (totalBytes <= maxJsonContentBytes) {
            return value;
        }
        if (prefixBudget < 0) {
            return "";
        }
        return value.substring(0, prefixEnd) + ELLIPSIS;
    }

    private static byte[] encode(Envelope env) {
        StringBuilder sb = new StringBuilder(256);
        sb.append('{');
        appendKey(sb, "schemaVersion", true);
        sb.append(SCHEMA_VERSION);
        appendKey(sb, "pid", false);
        if (env.pid == null) {
            sb.append("null");
        } else {
            sb.append(env.pid.longValue());
        }
        appendKey(sb, "appName", false);
        appendJsonString(sb, env.appName);
        appendKey(sb, "timestamp", false);
        appendJsonString(sb, env.timestamp);
        appendKey(sb, "bundleId", false);
        appendJsonString(sb, env.bundleId);
        appendKey(sb, "ruleId", false);
        appendJsonString(sb, env.ruleId);
        appendKey(sb, "qualifiedRuleId", false);
        appendJsonString(sb, env.qualifiedRuleId);
        appendKey(sb, "action", false);
        appendJsonString(sb, env.action);
        appendKey(sb, "user", false);
        appendJsonString(sb, env.user);
        appendKey(sb, "signature", false);
        appendJsonString(sb, env.signature);
        appendKey(sb, "message", false);
        appendJsonString(sb, env.message);
        appendKey(sb, "truncated", false);
        if (env.truncated) {
            sb.append("true");
        } else {
            sb.append("false");
        }
        sb.append('}');
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static final class Envelope {
        final Long pid;
        String appName;
        final String timestamp;
        String bundleId;
        String ruleId;
        String qualifiedRuleId;
        String action;
        String user;
        String signature;
        String message;
        boolean truncated;

        Envelope(
                Long pid,
                String appName,
                String timestamp,
                String bundleId,
                String ruleId,
                String qualifiedRuleId,
                String action,
                String user,
                String signature,
                String message,
                boolean truncated) {
            this.pid = pid;
            this.appName = appName;
            this.timestamp = timestamp;
            this.bundleId = bundleId;
            this.ruleId = ruleId;
            this.qualifiedRuleId = qualifiedRuleId;
            this.action = action;
            this.user = user;
            this.signature = signature;
            this.message = message;
            this.truncated = truncated;
        }
    }

    private static void appendKey(StringBuilder sb, String key, boolean first) {
        if (!first) {
            sb.append(',');
        }
        sb.append('"').append(key).append('"').append(':');
    }

    private static void appendJsonString(StringBuilder sb, String value) {
        if (value == null) {
            sb.append("null");
            return;
        }
        sb.append('"');
        appendEscaped(sb, value);
        sb.append('"');
    }

    private static void appendEscaped(StringBuilder sb, String value) {
        int len = value.length();
        for (int i = 0; i < len; i++) {
            char ch = value.charAt(i);
            if (ch == '"') {
                sb.append("\\\"");
            } else if (ch == '\\') {
                sb.append("\\\\");
            } else if (ch == '\b') {
                sb.append("\\b");
            } else if (ch == '\f') {
                sb.append("\\f");
            } else if (ch == '\n') {
                sb.append("\\n");
            } else if (ch == '\r') {
                sb.append("\\r");
            } else if (ch == '\t') {
                sb.append("\\t");
            } else if (ch < 0x20) {
                sb.append("\\u00");
                sb.append(HEX_DIGITS[(ch >> 4) & 0xF]);
                sb.append(HEX_DIGITS[ch & 0xF]);
            } else {
                sb.append(ch);
            }
        }
    }
}