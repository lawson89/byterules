package io.byterules.agent.runtime;

import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;

public final class NonVoidMethodAdvice {

    private NonVoidMethodAdvice() {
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
            @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object returnValue,
            @Advice.Thrown(readOnly = false) Throwable thrown) throws Throwable {
        Object result = RuleDispatcher.onExit(targetKey, targetClass, signature, self, args, returnValue, thrown);
        if (thrown == null) {
            returnValue = result;
        }
    }
}
