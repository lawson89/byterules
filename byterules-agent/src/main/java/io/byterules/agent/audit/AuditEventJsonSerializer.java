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

    public static final int SCHEMA_VERSION = 1;
    public static final int DEFAULT_MAX_BYTES = 8192;
    public static final int MIN_MAX_BYTES = 256;

    private static final String ELLIPSIS = "...";
    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    private AuditEventJsonSerializer() {
    }

    public static byte[] serialize(AuditEvent event, Long pid, String appName) {
        return serialize(event, pid, appName, DEFAULT_MAX_BYTES);
    }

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

        fitField(env, () -> env.message, v -> env.message = v, maxBytes);
        byte[] attempt = encode(env);
        if (attempt.length <= maxBytes) {
            return attempt;
        }

        fitField(env, () -> env.signature, v -> env.signature = v, maxBytes);
        attempt = encode(env);
        if (attempt.length <= maxBytes) {
            return attempt;
        }

        fitField(env, () -> env.user, v -> env.user = v, maxBytes);
        attempt = encode(env);
        if (attempt.length <= maxBytes) {
            return attempt;
        }

        fitField(env, () -> env.appName, v -> env.appName = v, maxBytes);
        attempt = encode(env);
        if (attempt.length <= maxBytes) {
            return attempt;
        }

        String originalAction = env.action;
        fitField(env, () -> env.action, v -> env.action = v, maxBytes);
        if (env.action != null && !env.action.isEmpty()) {
            attempt = encode(env);
            if (attempt.length <= maxBytes) {
                return attempt;
            }
        }

        // Last-resort fallback if bundleId/ruleId/qualifiedRuleId themselves exceed maxBytes
        env.qualifiedRuleId = null;
        env.ruleId = null;
        env.bundleId = null;
        env.action = originalAction;
        attempt = encode(env);
        if (attempt.length <= maxBytes) {
            return attempt;
        }
        fitField(env, () -> env.action, v -> env.action = v, maxBytes);
        return encode(env);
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
        if (maxJsonContentBytes < ELLIPSIS.length()) {
            return "";
        }
        int low = 0;
        int high = value.length();
        String best = ELLIPSIS;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            int safeEnd = adjustEndForSurrogatePair(value, mid);
            String candidate;
            if (safeEnd >= value.length()) {
                candidate = value;
            } else {
                candidate = value.substring(0, safeEnd) + ELLIPSIS;
            }
            int byteLen = jsonEscapedUtf8Length(candidate);
            if (byteLen <= maxJsonContentBytes) {
                best = candidate;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return best;
    }

    private static int adjustEndForSurrogatePair(String value, int end) {
        if (end <= 0 || end >= value.length()) {
            return end;
        }
        if (Character.isHighSurrogate(value.charAt(end - 1))
                && Character.isLowSurrogate(value.charAt(end))) {
            return end - 1;
        }
        return end;
    }

    private static int jsonEscapedUtf8Length(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        appendEscaped(sb, value);
        return sb.toString().getBytes(StandardCharsets.UTF_8).length;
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
        char bs = 92;
        for (int i = 0; i < len; i++) {
            char ch = value.charAt(i);
            if (ch == '"') {
                sb.append(bs).append('"');
            } else if (ch == bs) {
                sb.append(bs).append(bs);
            } else if (ch == 8) {
                sb.append(bs).append('b');
            } else if (ch == 12) {
                sb.append(bs).append('f');
            } else if (ch == 10) {
                sb.append(bs).append('n');
            } else if (ch == 13) {
                sb.append(bs).append('r');
            } else if (ch == 9) {
                sb.append(bs).append('t');
            } else if (ch < 0x20) {
                sb.append(bs).append("u00");
                sb.append(HEX_DIGITS[(ch >> 4) & 0xF]);
                sb.append(HEX_DIGITS[ch & 0xF]);
            } else {
                sb.append(ch);
            }
        }
    }
}