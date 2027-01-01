package io.byterules.agent.runtime;

import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.asm.Advice;

/**
 * Byte Buddy exit advice for {@code void} methods, forwarding calls to
 * {@link RuleDispatcher#onExit}.
 */
public final class VoidMethodExitAdvice {

    private VoidMethodExitAdvice() {
    }

    /**
     * Invoked at method exit ({@code @Advice.OnMethodExit}) for {@code void} methods.
     *
     * @param targetKey precomputed target key injected via {@link TargetKey}
     * @param targetClass declaring class of the intercepted method
     * @param signature formatted method signature
     * @param self target receiver ({@code null} for static methods)
     * @param args invocation arguments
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
            @Advice.Thrown Throwable thrown) throws Throwable {
        RuleDispatcher.onExit(targetKey, targetClass, signature, self, args, null, thrown);
    }
}
