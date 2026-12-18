package io.byterules.agent.runtime;

import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.asm.Advice;

public final class ConstructorExitAdvice {

    private ConstructorExitAdvice() {
    }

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
