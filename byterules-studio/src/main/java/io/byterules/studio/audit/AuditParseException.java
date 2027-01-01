package io.byterules.studio.audit;

/**
 * Thrown when an incoming UDP audit payload cannot be parsed or validated.
 */
public class AuditParseException extends RuntimeException {

    /** Creates an exception with the given detail message. */
    public AuditParseException(String message) {
        super(message);
    }

    /** Creates an exception with the given detail message and cause. */
    public AuditParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
