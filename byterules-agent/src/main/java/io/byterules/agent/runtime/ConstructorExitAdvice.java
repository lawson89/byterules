package io.byterules.agent.runtime;

import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.asm.Advice;

/**
 * Byte Buddy constructor-exit advice forwarding intercepted constructors to
 * {@link RuleDispatcher#onExit}.
 */
public final class ConstructorExitAdvice {

    private ConstructorExitAdvice() {
    }

    /**
     * Invoked at constructor exit ({@code @Advice.OnMethodExit}) to dispatch exit-phase handlers.
     *
     * @param targetKey precomputed target key injected via {@link TargetKey}
     * @param targetClass declaring class being constructed
     * @param signature formatted method signature
     * @param self the newly constructed instance
     * @param args constructor arguments
     * @throws Throwable if a blocking rule throws {@link io.byterules.bootstrap.RuleBlockedException}
     */
    @Advice.OnMethodExit
    public static void onExit(
            @TargetKey String targetKey,
            @Advice.Origin Class<?> targetClass,
            @Advice.Origin("#t.#m") String signature,
            @Advice.This Object self,
            @Advice.AllArguments Object[] args) throws Throwable {
        RuleDispatcher.onExit(targetKey, targetClass, signature, self, args, null, null);
    }
}
