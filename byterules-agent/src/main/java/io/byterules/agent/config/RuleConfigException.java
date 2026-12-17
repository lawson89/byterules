package io.byterules.agent.config;

public class RuleConfigException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RuleConfigException(String message) {
        super(message);
    }

    public RuleConfigException(String message, Throwable cause) {
        super(message, cause);
    }
}
