package io.byterules.bootstrap;

import java.time.Instant;
import java.util.Objects;

/**
 * Structured immutable audit event emitted by {@link InvocationContext} and {@link RuleDispatcher}.
 */
public final class AuditEvent {

    private final Instant timestamp;
    private final String bundleId;
    private final String ruleId;
    private final String action;
    private final String signature;
    private final String user;
    private final String message;

    public AuditEvent(
            Instant timestamp,
            String bundleId,
            String ruleId,
            String action,
            String signature,
            String user,
            String message) {
        if (timestamp == null) {
            this.timestamp = Instant.now();
        } else {
            this.timestamp = timestamp;
        }
        this.bundleId = normalizeNullable(bundleId);
        this.ruleId = normalizeNullable(ruleId);
        String normalizedAction = normalizeNullable(action);
        if (normalizedAction == null) {
            this.action = RuleMetadata.ACTION_AUDIT;
        } else {
            this.action = normalizedAction;
        }
        if (signature == null) {
            this.signature = "";
        } else {
            this.signature = signature;
        }
        if (user == null) {
            this.user = "anonymous";
        } else {
            this.user = user;
        }
        if (message == null) {
            this.message = "";
        } else {
            this.message = message;
        }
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

    public Instant getTimestamp() {
        return timestamp;
    }

    public String getBundleId() {
        return bundleId;
    }

    public String getRuleId() {
        return ruleId;
    }

    public String getQualifiedRuleId() {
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

    public String getSignature() {
        return signature;
    }

    public String getUser() {
        return user;
    }

    public String getMessage() {
        return message;
    }

    public String format() {
        StringBuilder sb = new StringBuilder();
        sb.append("[ByteRules][").append(action).append("][").append(timestamp.toString()).append("]");
        String qualifiedId = getQualifiedRuleId();
        if (qualifiedId != null) {
            sb.append("[rule=").append(qualifiedId).append("]");
        }
        sb.append("[user=").append(user).append("][").append(signature).append("] ").append(message);
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AuditEvent)) {
            return false;
        }
        AuditEvent that = (AuditEvent) o;
        return Objects.equals(timestamp, that.timestamp)
                && Objects.equals(bundleId, that.bundleId)
                && Objects.equals(ruleId, that.ruleId)
                && Objects.equals(action, that.action)
                && Objects.equals(signature, that.signature)
                && Objects.equals(user, that.user)
                && Objects.equals(message, that.message);
    }

    @Override
    public int hashCode() {
        return Objects.hash(timestamp, bundleId, ruleId, action, signature, user, message);
    }

    @Override
    public String toString() {
        return format();
    }
}
