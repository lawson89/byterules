package io.byterules.studio.dryrun;

import io.byterules.bootstrap.AuditEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Structured result of an in-process rule dry-run execution.
 */
public final class DryRunResult {

    private final DryRunOutcome outcome;
    private final long durationMillis;
    private final String blockedRuleId;
    private final String blockedMessage;
    private final Object initialReturnValue;
    private final Object finalReturnValue;
    private final boolean returnValueOverridden;
    private final String errorClassName;
    private final String errorMessage;
    private final String stackTrace;
    private final List<AuditEvent> auditEvents;
    private final Map<String, Object> contextSnapshot;

    public DryRunResult(
            DryRunOutcome outcome,
            long durationMillis,
            String blockedRuleId,
            String blockedMessage,
            Object initialReturnValue,
            Object finalReturnValue,
            boolean returnValueOverridden,
            String errorClassName,
            String errorMessage,
            String stackTrace,
            List<AuditEvent> auditEvents,
            Map<String, Object> contextSnapshot) {
        this.outcome = outcome;
        this.durationMillis = durationMillis;
        this.blockedRuleId = blockedRuleId;
        this.blockedMessage = blockedMessage;
        this.initialReturnValue = initialReturnValue;
        this.finalReturnValue = finalReturnValue;
        this.returnValueOverridden = returnValueOverridden;
        this.errorClassName = errorClassName;
        this.errorMessage = errorMessage;
        this.stackTrace = stackTrace;
        if (auditEvents == null || auditEvents.isEmpty()) {
            this.auditEvents = Collections.emptyList();
        } else {
            this.auditEvents = Collections.unmodifiableList(new ArrayList<>(auditEvents));
        }
        if (contextSnapshot == null || contextSnapshot.isEmpty()) {
            this.contextSnapshot = Collections.emptyMap();
        } else {
            this.contextSnapshot = Collections.unmodifiableMap(new LinkedHashMap<>(contextSnapshot));
        }
    }

    public DryRunOutcome getOutcome() {
        return outcome;
    }

    public long getDurationMillis() {
        return durationMillis;
    }

    public String getBlockedRuleId() {
        return blockedRuleId;
    }

    public String getBlockedMessage() {
        return blockedMessage;
    }

    public Object getInitialReturnValue() {
        return initialReturnValue;
    }

    public Object getFinalReturnValue() {
        return finalReturnValue;
    }

    public boolean isReturnValueOverridden() {
        return returnValueOverridden;
    }

    public String getErrorClassName() {
        return errorClassName;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getStackTrace() {
        return stackTrace;
    }

    public List<AuditEvent> getAuditEvents() {
        return auditEvents;
    }

    public Map<String, Object> getContextSnapshot() {
        return contextSnapshot;
    }
}
