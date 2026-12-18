package io.byterules.agent.runtime;

import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.asm.Advice;

public final class VoidMethodAdvice {

    private VoidMethodAdvice() {
    }

    @Advice.OnMethodEnter
    public static void onEnter(
            @TargetKey String targetKey,
            @Advice.Origin Class<?> targetClass,
            @Advice.Origin("#t.#m") String signature,
            @Advice.This(optional = true) Object self,
            @Advice.AllArguments Object[] args) throws Throwable {
        RuleDispatcher.onEnter(targetKey, targetClass, signature, self, args);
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
