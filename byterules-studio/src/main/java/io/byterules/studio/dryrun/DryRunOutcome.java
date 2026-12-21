package io.byterules.studio.dryrun;

/**
 * Outcome classification of an in-process rule dry-run.
 */
public enum DryRunOutcome {
    ALLOWED,
    BLOCKED,
    RETURN_OVERRIDDEN,
    COMPILE_ERROR,
    HANDLER_ERROR,
    TIMED_OUT
}
