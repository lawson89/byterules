package io.byterules.agent.compiler;

/**
 * Thrown when compiling or instantiating a Java or JEXL rule handler fails.
 */
public class RuleCompilationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates an exception with the given detail message. */
    public RuleCompilationException(String message) {
        super(message);
    }

    /** Creates an exception with the given detail message and cause. */
    public RuleCompilationException(String message, Throwable cause) {
        super(message, cause);
    }
}
