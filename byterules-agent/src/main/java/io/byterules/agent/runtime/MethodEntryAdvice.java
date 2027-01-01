package io.byterules.agent.runtime;

import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.asm.Advice;

/**
 * Byte Buddy method-entry advice forwarding intercepted calls to {@link RuleDispatcher#onEnter}.
 */
public final class MethodEntryAdvice {

    private MethodEntryAdvice() {
    }

    /**
     * Invoked at method entry ({@code @Advice.OnMethodEnter}) to dispatch entry-phase handlers.
     *
     * @param targetKey precomputed target key injected via {@link TargetKey}
     * @param targetClass declaring class of the intercepted method
     * @param signature formatted method signature
     * @param self target receiver ({@code null} for static methods)
     * @param args invocation arguments
     * @throws Throwable if a blocking rule throws {@link io.byterules.bootstrap.RuleBlockedException}
     */
    @Advice.OnMethodEnter
    public static void onEnter(
            @TargetKey String targetKey,
            @Advice.Origin Class<?> targetClass,
            @Advice.Origin("#t.#m") String signature,
            @Advice.This(optional = true) Object self,
            @Advice.AllArguments Object[] args) throws Throwable {
        RuleDispatcher.onEnter(targetKey, targetClass, signature, self, args);
    }
}
