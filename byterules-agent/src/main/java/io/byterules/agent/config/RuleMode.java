package io.byterules.agent.config;

/**
 * Operational mode classifying whether a rule is always active or gated behind test mode.
 */
public enum RuleMode {
    /** Security/policy rule active whenever its bundle is enabled. */
    SECURITY,
    /** Fault-injection or test rule active only when test mode is enabled. */
    TEST
}
