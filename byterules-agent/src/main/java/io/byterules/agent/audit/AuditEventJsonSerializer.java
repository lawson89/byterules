package io.byterules.agent.audit;

import io.byterules.bootstrap.AuditEvent;

import java.nio.charset.StandardCharsets;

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

        String timestamp = event.getTimestamp().toString();
        String bundleId = event.getBundleId();
        String ruleId = event.getRuleId();
        String qualifiedRuleId = event.getQualifiedRuleId();
        String action = event.getAction();
        String user = event.getUser();
        String signature = event.getSignature();
        String message = event.getMessage();

        byte[] full = encode(
                pid, appName, timestamp, bundleId, ruleId, qualifiedRuleId,
                action, user, signature, message, false);
        if (full.length <= maxBytes) {
            return full;
        }

        String curAppName = appName;
        String curUser = user;
        String curSignature = signature;
        String curMessage = message;
        String curBundleId = bundleId;
        String curRuleId = ruleId;
        String curQualifiedRuleId = qualifiedRuleId;

        curMessage = fitField(
                curMessage,
                maxBytes,
                pid, curAppName, timestamp, curBundleId, curRuleId, curQualifiedRuleId,
                action, curUser, curSignature, "");
        byte[] attempt = encode(
                pid, curAppName, timestamp, curBundleId, curRuleId, curQualifiedRuleId,
                action, curUser, curSignature, curMessage, true);
        if (attempt.length <= maxBytes) {
            return attempt;
        }

        curSignature = fitSignature(
                curSignature,
                maxBytes,
                pid, curAppName, timestamp, curBundleId, curRuleId, curQualifiedRuleId,
                action, curUser, curMessage);
        attempt = encode(
                pid, curAppName, timestamp, curBundleId, curRuleId, curQualifiedRuleId,
                action, curUser, curSignature, curMessage, true);
        if (attempt.length <= maxBytes) {
            return attempt;
        }

        curUser = fitUser(
                curUser,
                maxBytes,
                pid, curAppName, timestamp, curBundleId, curRuleId, curQualifiedRuleId,
                action, curSignature, curMessage);
        attempt = encode(
                pid, curAppName, timestamp, curBundleId, curRuleId, curQualifiedRuleId,
                action, curUser, curSignature, curMessage, true);
        if (attempt.length <= maxBytes) {
            return attempt;
        }

        curAppName = fitAppName(
                curAppName,
                maxBytes,
                pid, timestamp, curBundleId, curRuleId, curQualifiedRuleId,
                action, curUser, curSignature, curMessage);
        attempt = encode(
                pid, curAppName, timestamp, curBundleId, curRuleId, curQualifiedRuleId,
                action, curUser, curSignature, curMessage, true);
        if (attempt.length <= maxBytes) {
            return attempt;
        }

        String curAction = fitAction(
                action,
                maxBytes,
                pid, curAppName, timestamp, curBundleId, curRuleId, curQualifiedRuleId,
                curUser, curSignature, curMessage);
        if (curAction != null && !curAction.isEmpty()) {
            attempt = encode(
                    pid, curAppName, timestamp, curBundleId, curRuleId, curQualifiedRuleId,
                    curAction, curUser, curSignature, curMessage, true);
            if (attempt.length <= maxBytes) {
                return attempt;
            }
        }

        // Last-resort fallback if bundleId/ruleId/qualifiedRuleId themselves exceed maxBytes
        curQualifiedRuleId = null;
        curRuleId = null;
        curBundleId = null;
        attempt = encode(
                pid, curAppName, timestamp, null, null, null,
                action, curUser, curSignature, curMessage, true);
        if (attempt.length <= maxBytes) {
            return attempt;
        }
        curAction = fitAction(
                action,
                maxBytes,
                pid, curAppName, timestamp, null, null, null,
                curUser, curSignature, curMessage);
        return encode(
                pid, curAppName, timestamp, null, null, null,
                curAction, curUser, curSignature, curMessage, true);
    }

    private static String fitField(
            String value,
            int maxBytes,
            Long pid,
            String appName,
            String timestamp,
            String bundleId,
            String ruleId,
            String qualifiedRuleId,
            String action,
            String user,
            String signature,
            String unusedEmpty) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int baseLen = encode(
                pid, appName, timestamp, bundleId, ruleId, qualifiedRuleId,
                action, user, signature, "", true).length;
        int budget = maxBytes - baseLen;
        if (budget <= 0) {
            return "";
        }
        return truncateStringToJsonUtf8Budget(value, budget);
    }

    private static String fitSignature(
            String value,
            int maxBytes,
            Long pid,
            String appName,
            String timestamp,
            String bundleId,
            String ruleId,
            String qualifiedRuleId,
            String action,
            String user,
            String message) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int baseLen = encode(
                pid, appName, timestamp, bundleId, ruleId, qualifiedRuleId,
                action, user, "", message, true).length;
        int budget = maxBytes - baseLen;
        if (budget <= 0) {
            return "";
        }
        return truncateStringToJsonUtf8Budget(value, budget);
    }

    private static String fitUser(
            String value,
            int maxBytes,
            Long pid,
            String appName,
            String timestamp,
            String bundleId,
            String ruleId,
            String qualifiedRuleId,
            String action,
            String signature,
            String message) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int baseLen = encode(
                pid, appName, timestamp, bundleId, ruleId, qualifiedRuleId,
                action, "", signature, message, true).length;
        int budget = maxBytes - baseLen;
        if (budget <= 0) {
            return "";
        }
        return truncateStringToJsonUtf8Budget(value, budget);
    }

    private static String fitAppName(
            String value,
            int maxBytes,
            Long pid,
            String timestamp,
            String bundleId,
            String ruleId,
            String qualifiedRuleId,
            String action,
            String user,
            String signature,
            String message) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int baseLen = encode(
                pid, "", timestamp, bundleId, ruleId, qualifiedRuleId,
                action, user, signature, message, true).length;
        int budget = maxBytes - baseLen;
        if (budget <= 0) {
            return "";
        }
        return truncateStringToJsonUtf8Budget(value, budget);
    }

    private static String fitAction(
            String value,
            int maxBytes,
            Long pid,
            String appName,
            String timestamp,
            String bundleId,
            String ruleId,
            String qualifiedRuleId,
            String user,
            String signature,
            String message) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int baseLen = encode(
                pid, appName, timestamp, bundleId, ruleId, qualifiedRuleId,
                "", user, signature, message, true).length;
        int budget = maxBytes - baseLen;
        if (budget <= 0) {
            return "";
        }
        return truncateStringToJsonUtf8Budget(value, budget);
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

    private static byte[] encode(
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
        StringBuilder sb = new StringBuilder(256);
        sb.append('{');
        appendKey(sb, "schemaVersion", true);
        sb.append(SCHEMA_VERSION);
        appendKey(sb, "pid", false);
        if (pid == null) {
            sb.append("null");
        } else {
            sb.append(pid.longValue());
        }
        appendKey(sb, "appName", false);
        appendJsonString(sb, appName);
        appendKey(sb, "timestamp", false);
        appendJsonString(sb, timestamp);
        appendKey(sb, "bundleId", false);
        appendJsonString(sb, bundleId);
        appendKey(sb, "ruleId", false);
        appendJsonString(sb, ruleId);
        appendKey(sb, "qualifiedRuleId", false);
        appendJsonString(sb, qualifiedRuleId);
        appendKey(sb, "action", false);
        appendJsonString(sb, action);
        appendKey(sb, "user", false);
        appendJsonString(sb, user);
        appendKey(sb, "signature", false);
        appendJsonString(sb, signature);
        appendKey(sb, "message", false);
        appendJsonString(sb, message);
        appendKey(sb, "truncated", false);
        if (truncated) {
            sb.append("true");
        } else {
            sb.append("false");
        }
        sb.append('}');
        return sb.toString().getBytes(StandardCharsets.UTF_8);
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