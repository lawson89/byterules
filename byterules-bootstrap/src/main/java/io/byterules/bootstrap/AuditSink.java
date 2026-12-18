package io.byterules.bootstrap;

/**
 * Functional sink receiving formatted audit messages or structured {@link AuditEvent}s emitted via
 * {@link InvocationContext}.
 */
@FunctionalInterface
public interface AuditSink {

    void audit(String message);

    default void audit(AuditEvent event) {
        if (event != null) {
            audit(event.format());
        }
    }
}
