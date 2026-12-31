package io.byterules.bootstrap;

/**
 * Callback interface implemented by compiled Java or JEXL rule handlers and invoked on
 * intercepted method or constructor entry and exit with an {@link InvocationContext}.
 *
 * <p>Java rule authors may implement this interface directly or extend {@link AbstractRuleHandler}
 * for null-safe argument, return-value, audit, and enforcement helpers.
 */
public interface RuleHandler {

    /**
     * Returns metadata describing the bundle and rule associated with this handler.
     *
     * <p>Called by {@link RuleDispatcher} immediately before invoking
     * {@link #onEnter(InvocationContext)} or {@link #onExit(InvocationContext)} so the dispatcher
     * can bind the active rule onto {@link InvocationContext#setCurrentRule(RuleMetadata)} and
     * apply the correct {@code AUDIT}/{@code BLOCK}/{@code INJECT} behavior.
     *
     * @return the rule metadata, or {@code null} by default for unwrapped standalone handlers
     */
    default RuleMetadata metadata() {
        return null;
    }

    /**
     * Invoked on entry to an intercepted method or constructor before the target body executes.
     *
     * <p>Called by {@link RuleDispatcher#onEnter} (or directly via
     * {@link RuleDispatcher#invokeEnter} in tests and dry-run harnesses). The default
     * implementation is a no-op. Implementations may inspect arguments, read or mutate
     * {@link InvocationContext#ruleContext()}, emit audit events, or block execution via
     * {@link InvocationContext#enforce()}.
     *
     * @param ctx the per-invocation context for the intercepted call
     * @throws Throwable to abort the intercepted call (for example, {@link RuleBlockedException}
     *     thrown by {@link InvocationContext#enforce()})
     */
    default void onEnter(InvocationContext ctx) throws Throwable {
    }

    /**
     * Invoked on exit from an intercepted method or constructor after the target body returns or
     * throws an exception.
     *
     * <p>Called by {@link RuleDispatcher#onExit} (or directly via
     * {@link RuleDispatcher#invokeExit} in tests and dry-run harnesses). The default
     * implementation is a no-op. Implementations may inspect
     * {@link InvocationContext#returnValue()} and {@link InvocationContext#thrown()}, replace the
     * return value via {@link InvocationContext#setReturnValue(Object)}, emit audit events, or
     * enforce policy rules.
     *
     * @param ctx the per-invocation context for the intercepted call
     * @throws Throwable to propagate a violation or error from the intercepted call (for example,
     *     {@link RuleBlockedException} thrown by {@link InvocationContext#enforce()})
     */
    default void onExit(InvocationContext ctx) throws Throwable {
    }
}
