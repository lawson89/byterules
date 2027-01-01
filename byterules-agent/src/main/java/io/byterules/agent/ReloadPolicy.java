package io.byterules.agent;

import java.util.Locale;

/**
 * Controls how the ByteRules agent reloads rule bundles after initialization.
 */
public enum ReloadPolicy {
    /** Poll {@code .reload} trigger files in the background and reload when updated. */
    WATCH,
    /** Disable background polling; reload only on explicit {@code agentmain} re-attach or API calls. */
    MANUAL,
    /** Disable automatic reload polling and ignore reload requests. */
    NONE;

    /**
     * Parses a case-insensitive reload policy string ({@code watch}, {@code manual}, or {@code none}).
     *
     * @param rawValue the raw policy string
     * @return the matching {@link ReloadPolicy}
     * @throws IllegalArgumentException if {@code rawValue} is blank or unrecognized
     */
    public static ReloadPolicy parse(String rawValue) {
        if (rawValue == null || rawValue.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Invalid reload value '" + rawValue + "' (expected watch, manual, or none)");
        }
        String normalized = rawValue.trim().toLowerCase(Locale.ROOT);
        if ("watch".equals(normalized)) {
            return WATCH;
        }
        if ("manual".equals(normalized)) {
            return MANUAL;
        }
        if ("none".equals(normalized)) {
            return NONE;
        }
        throw new IllegalArgumentException(
                "Invalid reload value '" + rawValue + "' (expected watch, manual, or none)");
    }
}
