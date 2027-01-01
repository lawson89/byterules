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

    /**
     * Creates an immutable dry-run execution result.
     *
     * @param outcome classification outcome
     * @param durationMillis elapsed duration in milliseconds
     * @param blockedRuleId qualified ID of the blocking rule, if blocked
     * @param blockedMessage block message, if blocked
     * @param initialReturnValue return value before rule execution
     * @param finalReturnValue return value after rule execution
     * @param returnValueOverridden {@code true} if the rule overrode the return value
     * @param errorClassName exception class name on error, or {@code null}
     * @param errorMessage error message on failure, or {@code null}
     * @param stackTrace formatted stack trace on failure, or {@code null}
     * @param auditEvents captured audit events emitted during execution
     * @param contextSnapshot snapshot of {@link io.byterules.bootstrap.RuleContext} after execution
     */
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

    /** Returns the execution outcome classification. */
    public DryRunOutcome getOutcome() {
        return outcome;
    }

    /** Returns the elapsed execution duration in milliseconds. */
    public long getDurationMillis() {
        return durationMillis;
    }

    /** Returns the blocking rule ID when blocked, or {@code null}. */
    public String getBlockedRuleId() {
        return blockedRuleId;
    }

    /** Returns the block message when blocked, or {@code null}. */
    public String getBlockedMessage() {
        return blockedMessage;
    }

    /** Returns the initial return value passed to the dry-run. */
    public Object getInitialReturnValue() {
        return initialReturnValue;
    }

    /** Returns the final return value after rule execution. */
    public Object getFinalReturnValue() {
        return finalReturnValue;
    }

    /** Returns {@code true} if the rule overrode the return value. */
    public boolean isReturnValueOverridden() {
        return returnValueOverridden;
    }

    /** Returns the error exception class name, or {@code null}. */
    public String getErrorClassName() {
        return errorClassName;
    }

    /** Returns the error detail message, or {@code null}. */
    public String getErrorMessage() {
        return errorMessage;
    }

    /** Returns the formatted stack trace on error, or {@code null}. */
    public String getStackTrace() {
        return stackTrace;
    }

    /** Returns the unmodifiable list of audit events emitted during execution. */
    public List<AuditEvent> getAuditEvents() {
        return auditEvents;
    }

    /** Returns the unmodifiable snapshot of context attributes after execution. */
    public Map<String, Object> getContextSnapshot() {
        return contextSnapshot;
    }
}
