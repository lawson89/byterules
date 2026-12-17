package io.byterules.agent.compiler;

public class RuleCompilationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RuleCompilationException(String message) {
        super(message);
    }

    public RuleCompilationException(String message, Throwable cause) {
        super(message, cause);
    }
}
