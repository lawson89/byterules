package io.byterules.bootstrap;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable metadata describing the originating rule for a {@link RuleHandler}.
 */
public final class RuleMetadata {

    public static final String ACTION_AUDIT = "AUDIT";
    public static final String ACTION_BLOCK = "BLOCK";
    public static final String ACTION_INJECT = "INJECT";

    private final String bundleId;
    private final String ruleId;
    private final String action;
    private final String message;

    public RuleMetadata(String bundleId, String ruleId, String action, String message) {
        this.bundleId = normalizeNullable(bundleId);
        this.ruleId = normalizeNullable(ruleId);
        String normalizedAction = normalizeNullable(action);
        if (normalizedAction == null) {
            this.action = ACTION_AUDIT;
        } else {
            this.action = normalizedAction.toUpperCase(Locale.ROOT);
        }
        this.message = normalizeNullable(message);
    }

    private static String normalizeNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed;
    }

    public String getBundleId() {
        return bundleId;
    }

    public String getRuleId() {
        return ruleId;
    }

    public String getQualifiedId() {
        if (bundleId != null && ruleId != null) {
            return bundleId + ":" + ruleId;
        }
        if (ruleId != null) {
            return ruleId;
        }
        return bundleId;
    }

    public String getAction() {
        return action;
    }

    public String getMessage() {
        return message;
    }

    public String getEffectiveMessage() {
        if (message != null) {
            return message;
        }
        String qualifiedId = getQualifiedId();
        if (qualifiedId != null) {
            return "Rule violation: " + qualifiedId;
        }
        return "Rule violation";
    }

    public boolean isAudit() {
        return ACTION_AUDIT.equals(action);
    }

    public boolean isBlock() {
        return ACTION_BLOCK.equals(action);
    }

    public boolean isInject() {
        return ACTION_INJECT.equals(action);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RuleMetadata)) {
            return false;
        }
        RuleMetadata that = (RuleMetadata) o;
        return Objects.equals(bundleId, that.bundleId)
                && Objects.equals(ruleId, that.ruleId)
                && Objects.equals(action, that.action)
                && Objects.equals(message, that.message);
    }

    @Override
    public int hashCode() {
        return Objects.hash(bundleId, ruleId, action, message);
    }

    @Override
    public String toString() {
        return "RuleMetadata{bundleId='" + bundleId + "', ruleId='" + ruleId
                + "', action='" + action + "', message='" + message + "'}";
    }
}
