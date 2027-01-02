package io.byterules.studio.dryrun;

import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.RuleBlockedException;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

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

    /**
     * Creates a result representing a completed rule evaluation that was not blocked and did not fail.
     *
     * @param durationMillis elapsed duration in milliseconds
     * @param initialReturnValue return value before rule execution
     * @param finalReturnValue return value after rule execution
     * @param returnValueOverridden {@code true} if the rule overrode the return value
     * @param auditEvents captured audit events emitted during execution
     * @param contextSnapshot snapshot of context attributes after execution
     * @return a {@link DryRunOutcome#RETURN_OVERRIDDEN} or {@link DryRunOutcome#ALLOWED} result
     */
    public static DryRunResult allowed(
            long durationMillis,
            Object initialReturnValue,
            Object finalReturnValue,
            boolean returnValueOverridden,
            List<AuditEvent> auditEvents,
            Map<String, Object> contextSnapshot) {
        DryRunOutcome outcome;
        if (returnValueOverridden) {
            outcome = DryRunOutcome.RETURN_OVERRIDDEN;
        } else {
            outcome = DryRunOutcome.ALLOWED;
        }
        return new DryRunResult(
                outcome,
                durationMillis,
                null,
                null,
                initialReturnValue,
                finalReturnValue,
                returnValueOverridden,
                null,
                null,
                null,
                auditEvents,
                contextSnapshot);
    }

    /**
     * Creates a result representing a rule evaluation that enforced a block.
     *
     * @param durationMillis elapsed duration in milliseconds
     * @param blockedRuleId qualified ID of the blocking rule
     * @param blockedMessage block message emitted by the rule
     * @param initialReturnValue return value before rule execution
     * @param finalReturnValue return value after rule execution
     * @param returnValueOverridden {@code true} if the rule overrode the return value before blocking
     * @param auditEvents captured audit events emitted during execution
     * @param contextSnapshot snapshot of context attributes after execution
     * @return a {@link DryRunOutcome#BLOCKED} result
     */
    public static DryRunResult blocked(
            long durationMillis,
            String blockedRuleId,
            String blockedMessage,
            Object initialReturnValue,
            Object finalReturnValue,
            boolean returnValueOverridden,
            List<AuditEvent> auditEvents,
            Map<String, Object> contextSnapshot) {
        return new DryRunResult(
                DryRunOutcome.BLOCKED,
                durationMillis,
                blockedRuleId,
                blockedMessage,
                initialReturnValue,
                finalReturnValue,
                returnValueOverridden,
                RuleBlockedException.class.getName(),
                blockedMessage,
                null,
                auditEvents,
                contextSnapshot);
    }

    /**
     * Creates a result representing a dry-run that timed out or was cancelled before execution.
     *
     * @param durationMillis elapsed duration in milliseconds
     * @param timeoutMillis configured timeout in milliseconds
     * @param initialReturnValue return value supplied to the dry-run
     * @param auditEvents captured audit events emitted before timeout
     * @return a {@link DryRunOutcome#TIMED_OUT} result
     */
    public static DryRunResult timedOut(
            long durationMillis,
            long timeoutMillis,
            Object initialReturnValue,
            List<AuditEvent> auditEvents) {
        return new DryRunResult(
                DryRunOutcome.TIMED_OUT,
                durationMillis,
                null,
                null,
                initialReturnValue,
                initialReturnValue,
                false,
                TimeoutException.class.getName(),
                "Dry-run timed out after " + timeoutMillis + " ms",
                null,
                auditEvents,
                Collections.<String, Object>emptyMap());
    }

    /**
     * Creates a result representing a compilation, input, or handler execution failure.
     *
     * @param outcome failure outcome classification
     * @param durationMillis elapsed duration in milliseconds
     * @param initialReturnValue return value before rule execution
     * @param finalReturnValue return value after rule execution
     * @param returnValueOverridden {@code true} if the rule overrode the return value before failing
     * @param error throwable describing the failure (may be {@code null})
     * @param auditEvents captured audit events emitted before failure
     * @param contextSnapshot snapshot of context attributes after failure
     * @return a failure {@link DryRunResult}
     */
    public static DryRunResult error(
            DryRunOutcome outcome,
            long durationMillis,
            Object initialReturnValue,
            Object finalReturnValue,
            boolean returnValueOverridden,
            Throwable error,
            List<AuditEvent> auditEvents,
            Map<String, Object> contextSnapshot) {
        String className = null;
        String message = null;
        String formattedStackTrace = null;
        if (error != null) {
            className = error.getClass().getName();
            message = error.getMessage();
            formattedStackTrace = formatStackTrace(error);
        }
        return new DryRunResult(
                outcome,
                durationMillis,
                null,
                null,
                initialReturnValue,
                finalReturnValue,
                returnValueOverridden,
                className,
                message,
                formattedStackTrace,
                auditEvents,
                contextSnapshot);
    }

    private static String formatStackTrace(Throwable error) {
        StringWriter sw = new StringWriter();
        error.printStackTrace(new PrintWriter(sw));
        return sw.toString();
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
