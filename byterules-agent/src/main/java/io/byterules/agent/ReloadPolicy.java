package io.byterules.agent;

import java.util.Locale;

public enum ReloadPolicy {
    WATCH,
    MANUAL,
    NONE;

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
