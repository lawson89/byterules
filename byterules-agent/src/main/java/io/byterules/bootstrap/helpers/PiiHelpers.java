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

    /** Singleton instance exposed to JEXL rules as {@code pii}. */
    public static final PiiHelpers INSTANCE = new PiiHelpers();

    private static final String REDACTED = "[REDACTED]";

    private PiiHelpers() {
    }

    /**
     * Masks the local part of an email address while preserving the domain.
     *
     * @param value the email value to mask (may be {@code null})
     * @return the masked email address, {@code "***"} if malformed without a local part, or an
     *     empty string if {@code value} is {@code null} or blank
     */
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

    /**
     * Masks all digits of a Social Security number except the last 4 digits, preserving formatting
     * characters.
     *
     * @param value the SSN value to mask (may be {@code null})
     * @return the masked SSN, or an empty string if {@code value} is {@code null} or empty
     */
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

    /**
     * Masks all digits of a payment card number except the last 4 digits, preserving formatting
     * characters.
     *
     * @param value the card number value to mask (may be {@code null})
     * @return the masked card number, or an empty string if {@code value} is {@code null} or empty
     */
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

    /**
     * Returns a shallow copy of {@code map} with values for matching keys replaced by
     * {@code "[REDACTED]"}.
     *
     * <p>Key matching is case-insensitive and preserves iteration order via a
     * {@link LinkedHashMap}.
     *
     * @param map the source map (may be {@code null})
     * @param keys the key names to redact (case-insensitive)
     * @return a redacted copy, or an empty map if {@code map} is {@code null} or empty
     */
    public static Map<Object, Object> redactMap(Map<?, ?> map, String... keys) {
        if (map == null || map.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<String> normalizedKeys = new HashSet<>();
        if (keys != null) {
            for (String key : keys) {
                if (key != null) {
                    normalizedKeys.add(key.toLowerCase(Locale.ROOT));
                }
            }
        }
        Map<Object, Object> copy = new LinkedHashMap<>(map.size());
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
