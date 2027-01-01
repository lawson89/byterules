package io.byterules.agent.config;

/**
 * Thrown when a {@code bundle.toml} manifest cannot be read or fails schema/path validation.
 */
public class RuleConfigException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates an exception with the given detail message. */
    public RuleConfigException(String message) {
        super(message);
    }

    /** Creates an exception with the given detail message and cause. */
    public RuleConfigException(String message, Throwable cause) {
        super(message, cause);
    }
}
