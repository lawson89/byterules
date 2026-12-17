package io.byterules.bootstrap;

/**
 * Functional sink receiving formatted audit messages emitted via
 * {@link InvocationContext#audit(String)}.
 */
@FunctionalInterface
public interface AuditSink {

    void audit(String message);
}
