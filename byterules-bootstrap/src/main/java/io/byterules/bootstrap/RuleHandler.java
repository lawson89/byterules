package io.byterules.bootstrap;

public interface RuleHandler {

    default void onEnter(InvocationContext ctx) throws Throwable {
    }

    default void onExit(InvocationContext ctx) throws Throwable {
    }
}
