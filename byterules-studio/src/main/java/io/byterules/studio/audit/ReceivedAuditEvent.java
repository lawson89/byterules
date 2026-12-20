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
    private final String rawJson;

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
            boolean truncated,
            String rawJson) {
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
        this.rawJson = rawJson;
    }

    public long getSequence() {
        return sequence;
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }

    public Long getPid() {
        return pid;
    }

    public String getAppName() {
        return appName;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public String getBundleId() {
        return bundleId;
    }

    public String getRuleId() {
        return ruleId;
    }

    public String getQualifiedRuleId() {
        return qualifiedRuleId;
    }

    public String getAction() {
        return action;
    }

    public String getUser() {
        return user;
    }

    public String getSignature() {
        return signature;
    }

    public String getMessage() {
        return message;
    }

    public boolean isTruncated() {
        return truncated;
    }

    public String getRawJson() {
        return rawJson;
    }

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
                && Objects.equals(message, that.message)
                && Objects.equals(rawJson, that.rawJson);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                sequence, schemaVersion, pid, appName, timestamp,
                bundleId, ruleId, qualifiedRuleId, action, user,
                signature, message, truncated, rawJson);
    }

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
