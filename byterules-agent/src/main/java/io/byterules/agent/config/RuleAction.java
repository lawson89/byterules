package io.byterules.agent.config;

import java.util.Locale;
import java.util.Optional;

public enum RuleAction {
    LOG,
    BLOCK,
    INJECT;

    public static Optional<RuleAction> tryParse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        for (RuleAction candidate : values()) {
            if (candidate.name().equals(normalized)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    public static RuleAction parse(String value) {
        Optional<RuleAction> parsed = tryParse(value);
        if (parsed.isPresent()) {
            return parsed.get();
        }
        throw new IllegalArgumentException("Invalid RuleAction value: '" + value + "'. Expected LOG, BLOCK, or INJECT.");
    }
}
