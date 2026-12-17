package io.byterules.bootstrap;

/**
 * Callback interface implemented by compiled Java or JEXL rule handlers and invoked on
 * intercepted method entry and exit with an {@link InvocationContext}.
 */
public interface RuleHandler {

    default void onEnter(InvocationContext ctx) throws Throwable {
    }

    default void onExit(InvocationContext ctx) throws Throwable {
    }
}
