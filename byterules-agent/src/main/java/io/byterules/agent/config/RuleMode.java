package io.byterules.agent.config;

import java.util.Locale;
import java.util.Optional;

public enum RuleMode {
    SECURITY,
    TEST;

    public static Optional<RuleMode> tryParse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        for (RuleMode candidate : values()) {
            if (candidate.name().equals(normalized)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    public static RuleMode parse(String value) {
        Optional<RuleMode> parsed = tryParse(value);
        if (parsed.isPresent()) {
            return parsed.get();
        }
        throw new IllegalArgumentException("Invalid RuleMode value: '" + value + "'. Expected SECURITY or TEST.");
    }
}
