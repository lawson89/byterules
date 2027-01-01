package io.byterules.agent.config;

/**
 * Default enforcement action configured for a bundle or rule.
 */
public enum RuleAction {
    /** Emit an audit event without blocking execution. */
    AUDIT,
    /** Block the intercepted invocation by throwing {@link io.byterules.bootstrap.RuleBlockedException}. */
    BLOCK,
    /** Inject a synthetic fault or overridden return value during execution. */
    INJECT
}