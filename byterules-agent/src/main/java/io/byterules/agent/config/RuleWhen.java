package io.byterules.agent.config;

/**
 * Interception phase specifying when a rule handler is invoked.
 */
public enum RuleWhen {
    /** Invoke only on method entry. */
    ENTRY,
    /** Invoke only on method or constructor exit. */
    EXIT,
    /** Invoke on both method entry and exit. */
    BOTH;

    /** Returns {@code true} if this phase includes method entry. */
    public boolean isEntry() {
        return this == ENTRY || this == BOTH;
    }

    /** Returns {@code true} if this phase includes method or constructor exit. */
    public boolean isExit() {
        return this == EXIT || this == BOTH;
    }
}
