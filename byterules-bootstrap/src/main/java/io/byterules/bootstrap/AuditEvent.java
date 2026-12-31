package io.byterules.bootstrap;

import java.time.Instant;
import java.util.Objects;

/**
 * Structured immutable audit event emitted by {@link InvocationContext} and {@link RuleDispatcher}
 * and delivered to registered {@link AuditSink} instances.
 */
public final class AuditEvent {

    private final Instant timestamp;
    private final String bundleId;
    private final String ruleId;
    private final String action;
    private final String signature;
    private final String user;
    private final String message;

    /**
     * Creates an immutable audit event, normalizing {@code null} and blank fields to safe defaults.
     *
     * <p>Invoked by {@link InvocationContext#audit(String, String)}, rule handlers constructing
     * custom events, or tests/parsers verifying event formatting and equality.
     *
     * @param timestamp event instant; {@code null} defaults to {@link Instant#now()}
     * @param bundleId originating bundle identifier; {@code null} or blank normalizes to
     *     {@code null}
     * @param ruleId originating rule identifier; {@code null} or blank normalizes to {@code null}
     * @param action action label (for example, {@code AUDIT}, {@code BLOCK}, {@code INJECT}, or
     *     {@code ERROR}); {@code null} or blank defaults to {@link RuleMetadata#ACTION_AUDIT}
     * @param signature intercepted method or constructor signature; {@code null} normalizes to
     *     {@code ""}
     * @param user effective principal/user name; {@code null} defaults to {@code "anonymous"}
     * @param message event detail message; {@code null} normalizes to {@code ""}
     */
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
        this.bundleId = BootstrapStrings.normalizeNullable(bundleId);
        this.ruleId = BootstrapStrings.normalizeNullable(ruleId);
        String normalizedAction = BootstrapStrings.normalizeNullable(action);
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

    /**
     * Returns the instant when the event occurred.
     *
     * @return the event timestamp (never {@code null})
     */
    public Instant getTimestamp() {
        return timestamp;
    }

    /**
     * Returns the originating bundle identifier, if known.
     *
     * @return the bundle ID, or {@code null} if absent
     */
    public String getBundleId() {
        return bundleId;
    }

    /**
     * Returns the originating rule identifier, if known.
     *
     * @return the rule ID, or {@code null} if absent
     */
    public String getRuleId() {
        return ruleId;
    }

    /**
     * Returns the qualified rule identifier combining {@code bundleId} and {@code ruleId}.
     *
     * @return {@code "<bundleId>:<ruleId>"} when both are present, whichever single ID is present,
     *     or {@code null} when both are absent
     */
    public String getQualifiedRuleId() {
        return BootstrapStrings.formatQualifiedId(bundleId, ruleId);
    }

    /**
     * Returns the event action label (such as {@code AUDIT}, {@code BLOCK}, {@code INJECT}, or
     * {@code ERROR}).
     *
     * @return the action label (never {@code null})
     */
    public String getAction() {
        return action;
    }

    /**
     * Returns the intercepted method or constructor signature associated with this event.
     *
     * @return the signature string, or {@code ""} if absent (never {@code null})
     */
    public String getSignature() {
        return signature;
    }

    /**
     * Returns the principal/user recorded when the event was created.
     *
     * @return the user name, defaulting to {@code "anonymous"} when unset (never {@code null})
     */
    public String getUser() {
        return user;
    }

    /**
     * Returns the detail message for this event.
     *
     * @return the message string, or {@code ""} if absent (never {@code null})
     */
    public String getMessage() {
        return message;
    }

    /**
     * Formats this event as a single bracketed log line.
     *
     * <p>Called by {@link AuditSink#audit(AuditEvent)} by default, by {@link #toString()}, and by
     * log sinks writing plain-text audit entries. Format:
     * {@code [ByteRules][<action>][<timestamp>][rule=<qualifiedId>][user=<user>][<signature>] <message>}
     * (omitting {@code [rule=...]} when {@link #getQualifiedRuleId()} is {@code null}).
     *
     * @return the formatted audit line (never {@code null})
     */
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

    /**
     * Compares this event to another object for value equality across all fields.
     *
     * @param o the object to compare with
     * @return {@code true} if {@code o} is an {@code AuditEvent} with equal field values
     */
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

    /**
     * Computes a hash code consistent with {@link #equals(Object)}.
     *
     * @return hash code over all event fields
     */
    @Override
    public int hashCode() {
        return Objects.hash(timestamp, bundleId, ruleId, action, signature, user, message);
    }

    /**
     * Returns the formatted single-line representation of this event by delegating to
     * {@link #format()}.
     *
     * @return the formatted audit line
     */
    @Override
    public String toString() {
        return format();
    }
}
