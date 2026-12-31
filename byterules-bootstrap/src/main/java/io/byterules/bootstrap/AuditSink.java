package io.byterules.bootstrap;

/**
 * Functional sink receiving formatted audit messages or structured {@link AuditEvent}s emitted via
 * {@link InvocationContext} and dispatched by {@link RuleDispatcher}.
 *
 * <p>Registered either as the primary sink via {@link RuleDispatcher#setAuditSink(AuditSink)} or
 * as a secondary fan-out listener via {@link RuleDispatcher#addAuditSink(AuditSink)}.
 */
@FunctionalInterface
public interface AuditSink {

    /**
     * Records a pre-formatted audit message line.
     *
     * <p>Invoked directly when callers emit plain string messages, and as the default fallback
     * from {@link #audit(AuditEvent)} when an implementation does not override structured event
     * handling.
     *
     * @param message the formatted audit message to record
     */
    void audit(String message);

    /**
     * Records a structured audit event.
     *
     * <p>Invoked by {@link InvocationContext} and {@link RuleDispatcher} when rules emit
     * structured {@link AuditEvent} instances (for example, from {@code enforce()}, {@code audit()},
     * or isolated {@code AUDIT} handler errors). The default implementation formats non-null
     * events via {@link AuditEvent#format()} and delegates to {@link #audit(String)}.
     *
     * @param event the structured audit event to record; {@code null} events are ignored by the
     *     default implementation
     */
    default void audit(AuditEvent event) {
        if (event != null) {
            audit(event.format());
        }
    }
}
