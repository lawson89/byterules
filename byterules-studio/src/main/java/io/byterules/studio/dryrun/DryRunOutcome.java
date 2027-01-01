package io.byterules.studio.dryrun;

/**
 * Outcome classification of an in-process rule dry-run.
 */
public enum DryRunOutcome {
    /** Rule execution completed without blocking or overriding the return value. */
    ALLOWED,
    /** Rule blocked the invocation by throwing {@link io.byterules.bootstrap.RuleBlockedException}. */
    BLOCKED,
    /** Rule completed without blocking and overrode the invocation return value. */
    RETURN_OVERRIDDEN,
    /** Bundle loading or rule compilation failed before execution. */
    COMPILE_ERROR,
    /** Rule handler threw an unexpected exception during execution. */
    HANDLER_ERROR,
    /** Rule execution exceeded the configured timeout. */
    TIMED_OUT
}
