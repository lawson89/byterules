package io.byterules.studio.audit;

/**
 * Thrown when an incoming UDP audit payload cannot be parsed or validated.
 */
public class AuditParseException extends RuntimeException {

    public AuditParseException(String message) {
        super(message);
    }

    public AuditParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
