package io.byterules.bootstrap;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable metadata describing the originating bundle, rule ID, action mode, and default message
 * for a {@link RuleHandler}.
 */
public final class RuleMetadata {

    /**
     * Action mode indicating the rule logs audit events and isolates non-fatal handler errors.
     */
    public static final String ACTION_AUDIT = "AUDIT";

    /**
     * Action mode indicating the rule emits a block event and throws {@link RuleBlockedException}
     * on enforcement.
     */
    public static final String ACTION_BLOCK = "BLOCK";

    /**
     * Action mode indicating the rule performs fault or value injection (emitting an {@code INJECT}
     * event without throwing {@link RuleBlockedException} on enforcement).
     */
    public static final String ACTION_INJECT = "INJECT";

    private final String bundleId;
    private final String ruleId;
    private final String action;
    private final String message;

    /**
     * Creates immutable rule metadata, normalizing blank strings to {@code null} and upper-casing
     * {@code action} using {@link Locale#ROOT}.
     *
     * <p>Typically invoked by the agent rule compiler when wrapping compiled handlers or by unit
     * tests.
     *
     * @param bundleId the originating bundle identifier ({@code null}/blank normalizes to
     *     {@code null})
     * @param ruleId the originating rule identifier ({@code null}/blank normalizes to {@code null})
     * @param action the enforcement mode ({@code null}/blank defaults to {@link #ACTION_AUDIT})
     * @param message the default violation or audit message ({@code null}/blank normalizes to
     *     {@code null})
     */
    public RuleMetadata(String bundleId, String ruleId, String action, String message) {
        this.bundleId = BootstrapStrings.normalizeNullable(bundleId);
        this.ruleId = BootstrapStrings.normalizeNullable(ruleId);
        String normalizedAction = BootstrapStrings.normalizeNullable(action);
        if (normalizedAction == null) {
            this.action = ACTION_AUDIT;
        } else {
            this.action = normalizedAction.toUpperCase(Locale.ROOT);
        }
        this.message = BootstrapStrings.normalizeNullable(message);
    }

    /**
     * Returns the originating bundle identifier.
     *
     * @return the bundle ID, or {@code null} if unset
     */
    public String getBundleId() {
        return bundleId;
    }

    /**
     * Returns the originating rule identifier.
     *
     * @return the rule ID, or {@code null} if unset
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
    public String getQualifiedId() {
        return BootstrapStrings.formatQualifiedId(bundleId, ruleId);
    }

    /**
     * Returns the normalized upper-case action mode (for example, {@code AUDIT}, {@code BLOCK}, or
     * {@code INJECT}).
     *
     * @return the action mode (never {@code null})
     */
    public String getAction() {
        return action;
    }

    /**
     * Returns the explicitly configured default message, if any.
     *
     * @return the message, or {@code null} if unset
     */
    public String getMessage() {
        return message;
    }

    /**
     * Returns the effective violation or audit message for this rule.
     *
     * <p>Called by {@link InvocationContext#enforce(String)} when no custom message is supplied.
     *
     * @return {@link #getMessage()} if non-null, otherwise {@code "Rule violation: <qualifiedId>"}
     *     if {@link #getQualifiedId()} is non-null, or {@code "Rule violation"}
     */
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

    /**
     * Reports whether this rule's action mode is {@link #ACTION_AUDIT}.
     *
     * <p>Used by {@link RuleDispatcher} to isolate handler exceptions and by
     * {@link InvocationContext#enforce(String)} to emit an {@code AUDIT} event instead of throwing.
     *
     * @return {@code true} if {@link #getAction()} equals {@link #ACTION_AUDIT}; {@code false}
     *     otherwise
     */
    public boolean isAudit() {
        return ACTION_AUDIT.equals(action);
    }

    /**
     * Reports whether this rule's action mode is {@link #ACTION_INJECT}.
     *
     * <p>Used by {@link InvocationContext#enforce(String)} to emit an {@code INJECT} event without
     * throwing {@link RuleBlockedException}.
     *
     * @return {@code true} if {@link #getAction()} equals {@link #ACTION_INJECT}; {@code false}
     *     otherwise
     */
    public boolean isInject() {
        return ACTION_INJECT.equals(action);
    }

    /**
     * Compares this metadata instance to another object for value equality across all fields.
     *
     * @param o the object to compare with
     * @return {@code true} if {@code o} is a {@code RuleMetadata} with equal field values
     */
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

    /**
     * Computes a hash code consistent with {@link #equals(Object)}.
     *
     * @return hash code over all metadata fields
     */
    @Override
    public int hashCode() {
        return Objects.hash(bundleId, ruleId, action, message);
    }

    /**
     * Returns a diagnostic string containing all metadata fields.
     *
     * @return a human-readable representation of this metadata
     */
    @Override
    public String toString() {
        return "RuleMetadata{bundleId='" + bundleId + "', ruleId='" + ruleId
                + "', action='" + action + "', message='" + message + "'}";
    }
}
