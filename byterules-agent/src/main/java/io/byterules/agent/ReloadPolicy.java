package io.byterules.agent;

import java.util.Locale;

/**
 * Controls how the ByteRules agent reloads rule bundles after initialization.
 */
public enum ReloadPolicy {
    /** Poll {@code .reload} trigger files in the background and reload when updated. */
    WATCH,
    /** Disable automatic reload polling; rules remain fixed at the startup snapshot. */
    NONE;

    /**
     * Parses a case-insensitive reload policy string ({@code watch} or {@code none}).
     *
     * @param rawValue the raw policy string
     * @return the matching {@link ReloadPolicy}
     * @throws IllegalArgumentException if {@code rawValue} is blank or unrecognized
     */
    public static ReloadPolicy parse(String rawValue) {
        if (rawValue == null || rawValue.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Invalid reload value '" + rawValue + "' (expected watch or none)");
        }
        String normalized = rawValue.trim().toLowerCase(Locale.ROOT);
        if ("watch".equals(normalized)) {
            return WATCH;
        }
        if ("none".equals(normalized)) {
            return NONE;
        }
        throw new IllegalArgumentException(
                "Invalid reload value '" + rawValue + "' (expected watch or none)");
    }
}