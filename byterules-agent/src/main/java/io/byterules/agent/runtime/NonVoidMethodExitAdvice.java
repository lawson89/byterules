package io.byterules.agent.runtime;

import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;

/**
 * Byte Buddy exit advice for non-void methods, forwarding calls to {@link RuleDispatcher#onExit}
 * and applying return-value overrides when no exception was thrown.
 */
public final class NonVoidMethodExitAdvice {

    private NonVoidMethodExitAdvice() {
    }

    /**
     * Invoked at method exit ({@code @Advice.OnMethodExit}) for non-void methods.
     *
     * @param targetKey precomputed target key injected via {@link TargetKey}
     * @param targetClass declaring class of the intercepted method
     * @param signature formatted method signature
     * @param self target receiver ({@code null} for static methods)
     * @param args invocation arguments
     * @param returnValue original return value (updated in place if overridden by a rule)
     * @param thrown exception thrown by the target method, or {@code null} on normal return
     * @throws Throwable if a blocking or injecting rule throws an exception
     */
    @Advice.OnMethodExit(onThrowable = Throwable.class)
    public static void onExit(
            @TargetKey String targetKey,
            @Advice.Origin Class<?> targetClass,
            @Advice.Origin("#t.#m") String signature,
            @Advice.This(optional = true) Object self,
            @Advice.AllArguments Object[] args,
            @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object returnValue,
            @Advice.Thrown Throwable thrown) throws Throwable {
        Object result = RuleDispatcher.onExit(targetKey, targetClass, signature, self, args, returnValue, thrown);
        if (thrown == null) {
            returnValue = result;
        }
    }
}
