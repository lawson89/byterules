package io.byterules.bootstrap;

@FunctionalInterface
public interface AuditSink {

    void audit(String message);
}
