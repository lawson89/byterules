package io.byterules.studio.dryrun;

/**
 * Execution phase(s) to simulate during a dry-run.
 */
public enum DryRunPhase {
    /** Invoke only {@code onEnter}. */
    ENTRY,
    /** Invoke only {@code onExit}. */
    EXIT,
    /** Invoke {@code onEnter} followed by {@code onExit}. */
    BOTH
}
