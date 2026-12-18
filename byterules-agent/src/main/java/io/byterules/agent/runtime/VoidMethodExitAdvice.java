package io.byterules.agent.runtime;

import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.asm.Advice;

public final class VoidMethodExitAdvice {

    private VoidMethodExitAdvice() {
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class)
    public static void onExit(
            @TargetKey String targetKey,
            @Advice.Origin Class<?> targetClass,
            @Advice.Origin("#t.#m") String signature,
            @Advice.This(optional = true) Object self,
            @Advice.AllArguments Object[] args,
            @Advice.Thrown(readOnly = false) Throwable thrown) throws Throwable {
        RuleDispatcher.onExit(targetKey, targetClass, signature, self, args, null, thrown);
    }
}
