package io.byterules.bootstrap.helpers;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Stateless, null-tolerant PII masking and map redaction helpers shared between JEXL rules
 * ({@code pii.*}) and Java handlers.
 */
public final class PiiHelpers {

    public static final PiiHelpers INSTANCE = new PiiHelpers();

    private static final String REDACTED = "[REDACTED]";

    private PiiHelpers() {
    }

    public static String maskEmail(Object value) {
        if (value == null) {
            return "";
        }
        String raw = String.valueOf(value).trim();
        if (raw.isEmpty()) {
            return "";
        }
        int at = raw.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        String domain = raw.substring(at);
        if (at == 1) {
            return "*" + domain;
        }
        return raw.charAt(0) + "***" + domain;
    }

    public static String maskSsn(Object value) {
        if (value == null) {
            return "";
        }
        String raw = String.valueOf(value);
        if (raw.isEmpty()) {
            return "";
        }
        return maskKeepingLastDigits(raw, 4);
    }

    public static String maskCreditCard(Object value) {
        if (value == null) {
            return "";
        }
        String raw = String.valueOf(value);
        if (raw.isEmpty()) {
            return "";
        }
        return maskKeepingLastDigits(raw, 4);
    }

    public static Map<Object, Object> redactMap(Map<?, ?> map, String... keys) {
        if (map == null || map.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<String> normalizedKeys = new HashSet<String>();
        if (keys != null) {
            for (String key : keys) {
                if (key != null) {
                    normalizedKeys.add(key.toLowerCase(Locale.ROOT));
                }
            }
        }
        Map<Object, Object> copy = new LinkedHashMap<Object, Object>(map.size());
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            Object k = entry.getKey();
            if (k != null && normalizedKeys.contains(String.valueOf(k).toLowerCase(Locale.ROOT))) {
                copy.put(k, REDACTED);
            } else {
                copy.put(k, entry.getValue());
            }
        }
        return copy;
    }

    private static String maskKeepingLastDigits(String raw, int visibleDigits) {
        int totalDigits = 0;
        for (int i = 0; i < raw.length(); i++) {
            if (Character.isDigit(raw.charAt(i))) {
                totalDigits++;
            }
        }
        int digitsToMask = Math.max(0, totalDigits - visibleDigits);
        StringBuilder out = new StringBuilder(raw.length());
        int seenDigits = 0;
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (Character.isDigit(ch)) {
                if (seenDigits < digitsToMask) {
                    out.append('*');
                } else {
                    out.append(ch);
                }
                seenDigits++;
            } else {
                out.append(ch);
            }
        }
        return out.toString();
    }
}
