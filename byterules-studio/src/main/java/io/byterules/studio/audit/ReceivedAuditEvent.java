package io.byterules.studio.audit;

import java.util.Objects;

/**
 * Immutable audit event envelope received over loopback UDP by ByteRules Studio.
 */
public final class ReceivedAuditEvent {

    private final long sequence;
    private final int schemaVersion;
    private final Long pid;
    private final String appName;
    private final String timestamp;
    private final String bundleId;
    private final String ruleId;
    private final String qualifiedRuleId;
    private final String action;
    private final String user;
    private final String signature;
    private final String message;
    private final boolean truncated;

    /**
     * Creates an immutable received audit event.
     *
     * @param sequence monotonic sequence assigned by the receiver
     * @param schemaVersion envelope schema version
     * @param pid emitting process ID (may be {@code null})
     * @param appName emitting application name (may be {@code null})
     * @param timestamp ISO-8601 timestamp string
     * @param bundleId bundle identifier (may be {@code null})
     * @param ruleId rule identifier (may be {@code null})
     * @param qualifiedRuleId qualified {@code bundleId:ruleId} identifier (may be {@code null})
     * @param action action label (e.g. {@code AUDIT}, {@code BLOCK}, {@code INJECT})
     * @param user principal/user label (may be {@code null})
     * @param signature intercepted method signature (may be {@code null})
     * @param message event detail message (may be {@code null})
     * @param truncated {@code true} if the sender truncated fields to fit the datagram budget
     */
    public ReceivedAuditEvent(
            long sequence,
            int schemaVersion,
            Long pid,
            String appName,
            String timestamp,
            String bundleId,
            String ruleId,
            String qualifiedRuleId,
            String action,
            String user,
            String signature,
            String message,
            boolean truncated) {
        this.sequence = sequence;
        this.schemaVersion = schemaVersion;
        this.pid = pid;
        this.appName = appName;
        this.timestamp = timestamp;
        this.bundleId = bundleId;
        this.ruleId = ruleId;
        this.qualifiedRuleId = qualifiedRuleId;
        this.action = action;
        this.user = user;
        this.signature = signature;
        this.message = message;
        this.truncated = truncated;
    }

    /** Returns the receiver-assigned monotonic sequence number. */
    public long getSequence() {
        return sequence;
    }

    /** Returns the envelope schema version. */
    public int getSchemaVersion() {
        return schemaVersion;
    }

    /** Returns the emitting process ID, or {@code null} if unavailable. */
    public Long getPid() {
        return pid;
    }

    /** Returns the emitting application name, or {@code null}. */
    public String getAppName() {
        return appName;
    }

    /** Returns the ISO-8601 timestamp string. */
    public String getTimestamp() {
        return timestamp;
    }

    /** Returns the bundle ID, or {@code null}. */
    public String getBundleId() {
        return bundleId;
    }

    /** Returns the rule ID, or {@code null}. */
    public String getRuleId() {
        return ruleId;
    }

    /** Returns the qualified rule ID ({@code bundleId:ruleId}), or {@code null}. */
    public String getQualifiedRuleId() {
        return qualifiedRuleId;
    }

    /** Returns the event action label. */
    public String getAction() {
        return action;
    }

    /** Returns the principal/user label, or {@code null}. */
    public String getUser() {
        return user;
    }

    /** Returns the intercepted method signature, or {@code null}. */
    public String getSignature() {
        return signature;
    }

    /** Returns the event message, or {@code null}. */
    public String getMessage() {
        return message;
    }

    /** Returns {@code true} if the sender truncated one or more fields to fit the UDP budget. */
    public boolean isTruncated() {
        return truncated;
    }

    /** Returns a compact display label combining {@link #getAppName()} and {@link #getPid()}. */
    public String getAppDisplayLabel() {
        boolean hasApp = appName != null && !appName.trim().isEmpty();
        if (hasApp && pid != null) {
            return appName + " (" + pid + ")";
        }
        if (hasApp) {
            return appName;
        }
        if (pid != null) {
            return "pid:" + pid;
        }
        return "unknown";
    }

    /** Returns the best available rule identifier for table display, or {@code "-"} if absent. */
    public String getDisplayRuleId() {
        if (qualifiedRuleId != null && !qualifiedRuleId.trim().isEmpty()) {
            return qualifiedRuleId;
        }
        boolean hasBundle = bundleId != null && !bundleId.trim().isEmpty();
        boolean hasRule = ruleId != null && !ruleId.trim().isEmpty();
        if (hasBundle && hasRule) {
            return bundleId + ":" + ruleId;
        }
        if (hasRule) {
            return ruleId;
        }
        if (hasBundle) {
            return bundleId;
        }
        return "-";
    }

    /** {@inheritDoc} */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ReceivedAuditEvent)) {
            return false;
        }
        ReceivedAuditEvent that = (ReceivedAuditEvent) o;
        return sequence == that.sequence
                && schemaVersion == that.schemaVersion
                && truncated == that.truncated
                && Objects.equals(pid, that.pid)
                && Objects.equals(appName, that.appName)
                && Objects.equals(timestamp, that.timestamp)
                && Objects.equals(bundleId, that.bundleId)
                && Objects.equals(ruleId, that.ruleId)
                && Objects.equals(qualifiedRuleId, that.qualifiedRuleId)
                && Objects.equals(action, that.action)
                && Objects.equals(user, that.user)
                && Objects.equals(signature, that.signature)
                && Objects.equals(message, that.message);
    }

    /** {@inheritDoc} */
    @Override
    public int hashCode() {
        return Objects.hash(
                sequence, schemaVersion, pid, appName, timestamp,
                bundleId, ruleId, qualifiedRuleId, action, user,
                signature, message, truncated);
    }

    /** {@inheritDoc} */
    @Override
    public String toString() {
        return "ReceivedAuditEvent{"
                + "sequence=" + sequence
                + ", schemaVersion=" + schemaVersion
                + ", pid=" + pid
                + ", appName='" + appName + "'"
                + ", timestamp='" + timestamp + "'"
                + ", qualifiedRuleId='" + qualifiedRuleId + "'"
                + ", action='" + action + "'"
                + ", truncated=" + truncated
                + '}';
    }
}
