package io.byterules.agent.config;

import java.util.Locale;
import java.util.Optional;

public enum RuleWhen {
    ENTRY,
    EXIT,
    BOTH;

    public boolean isEntry() {
        return this == ENTRY || this == BOTH;
    }

    public boolean isExit() {
        return this == EXIT || this == BOTH;
    }

    public static Optional<RuleWhen> tryParse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        for (RuleWhen candidate : values()) {
            if (candidate.name().equals(normalized)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    public static RuleWhen parse(String value) {
        Optional<RuleWhen> parsed = tryParse(value);
        if (parsed.isPresent()) {
            return parsed.get();
        }
        throw new IllegalArgumentException("Invalid RuleWhen value: '" + value + "'. Expected ENTRY, EXIT, or BOTH.");
    }
}
