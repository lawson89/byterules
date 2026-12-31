package io.byterules.bootstrap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Static runtime bridge residing on the bootstrap classpath and invoked by instrumented bytecode
 * on method and constructor entry/exit.
 *
 * <p>Coordinates:
 * <ul>
 *   <li>Atomic, lock-free access to the active {@link RuleRegistry} swapped during agent startup,
 *       reload, and shutdown.</li>
 *   <li>Thread-local re-entrancy protection ({@link #isInAgent()} and {@link #runAsAgent(Runnable)})
 *       so JDK calls executed inside rule handlers or audit sinks do not recurse back into
 *       dispatch.</li>
 *   <li>Primary and secondary {@link AuditSink} fan-out with runtime exception isolation.</li>
 *   <li>Per-handler {@link RuleMetadata} binding, {@code AUDIT} failure isolation, and
 *       return-value override handling on exit.</li>
 * </ul>
 */
public final class RuleDispatcher {

    private static final ThreadLocal<Boolean> IN_AGENT = new ThreadLocal<>();
    private static final CopyOnWriteArrayList<AuditSink> AUDIT_LISTENERS = new CopyOnWriteArrayList<>();
    private static final AuditSink DEFAULT_AUDIT_SINK = System.err::println;
    private static volatile RuleRegistry registry = RuleRegistry.empty();
    private static volatile AuditSink auditSink = DEFAULT_AUDIT_SINK;

    static final AuditSink DISPATCHING_AUDIT_SINK = new AuditSink() {
        @Override
        public void audit(String message) {
            dispatchMessageToAuditSinks(message);
        }

        @Override
        public void audit(AuditEvent event) {
            if (event == null) {
                return;
            }
            dispatchEventToAuditSinks(event);
        }
    };

    private static void dispatchMessageToAuditSinks(String message) {
        try {
            auditSink.audit(message);
        } catch (RuntimeException ex) {
            reportAuditSinkFailure(ex, message);
        }
        for (AuditSink listener : AUDIT_LISTENERS) {
            try {
                listener.audit(message);
            } catch (RuntimeException ignored) {
                // Secondary listener failures must not disrupt primary sink or rule enforcement.
            }
        }
    }

    private static void dispatchEventToAuditSinks(AuditEvent event) {
        try {
            auditSink.audit(event);
        } catch (RuntimeException ex) {
            reportAuditSinkFailure(ex, event.format());
        }
        for (AuditSink listener : AUDIT_LISTENERS) {
            try {
                listener.audit(event);
            } catch (RuntimeException ignored) {
                // Secondary listener failures must not disrupt primary sink or rule enforcement.
            }
        }
    }

    private static void reportAuditSinkFailure(RuntimeException ex, String fallbackMessage) {
        try {
            System.err.println(
                    "[ByteRules] AuditSink failure (" + ex.getClass().getName() + "): "
                            + ex.getMessage() + " | event=" + fallbackMessage);
        } catch (RuntimeException ignored) {
            // Never let best-effort diagnostic logging escape into application code.
        }
    }

    private RuleDispatcher() {
    }

    /**
     * Atomically replaces the active {@link RuleRegistry} used by {@link #onEnter} and
     * {@link #onExit}.
     *
     * <p>Called by the agent rule lifecycle (for example, {@code DynamicRuleManager}) on initial
     * load, hot reload, and shutdown. The reference is stored in a {@code volatile} field so all
     * application threads observe the swap without locking.
     *
     * @param newRegistry the new registry to install; {@code null} resets to
     *     {@link RuleRegistry#empty()}
     */
    public static void setRegistry(RuleRegistry newRegistry) {
        if (newRegistry == null) {
            registry = RuleRegistry.empty();
        } else {
            registry = newRegistry;
        }
    }

    /**
     * Returns the currently active {@link RuleRegistry}.
     *
     * <p>Called by agent internals, diagnostics, or tests to inspect the installed registry.
     *
     * @return the active {@link RuleRegistry}; never {@code null} (defaults to
     *     {@link RuleRegistry#empty()})
     */
    public static RuleRegistry getRegistry() {
        return registry;
    }

    /**
     * Sets the primary {@link AuditSink} that receives all audit messages and structured events.
     *
     * <p>Called by the agent runtime or host application during initialization or teardown. Any
     * {@link RuntimeException} thrown by the primary sink during dispatch is caught and logged to
     * {@link System#err} without disrupting rule execution.
     *
     * @param newAuditSink the primary sink to install; {@code null} restores the default
     *     {@code System.err::println} sink
     */
    public static void setAuditSink(AuditSink newAuditSink) {
        if (newAuditSink == null) {
            auditSink = DEFAULT_AUDIT_SINK;
        } else {
            auditSink = newAuditSink;
        }
    }

    /**
     * Returns the currently configured primary {@link AuditSink}.
     *
     * <p>Called by host applications, tests, or tooling inspecting audit routing.
     *
     * @return the active primary {@link AuditSink}; never {@code null}
     */
    public static AuditSink getAuditSink() {
        return auditSink;
    }

    /**
     * Registers a secondary {@link AuditSink} listener to receive fan-out copies of all emitted
     * audit messages and {@link AuditEvent}s.
     *
     * <p>Called by embedded tooling, dry-run harnesses, or host integrations (such as in-memory
     * audit buffers or UDP audit senders). Backed by a {@link CopyOnWriteArrayList} using
     * {@code addIfAbsent}, so duplicate registrations are ignored. {@link RuntimeException}s
     * thrown by secondary listeners are swallowed silently.
     *
     * @param sink the secondary listener to attach; {@code null} is ignored
     */
    public static void addAuditSink(AuditSink sink) {
        if (sink != null) {
            AUDIT_LISTENERS.addIfAbsent(sink);
        }
    }

    /**
     * Removes a previously registered secondary {@link AuditSink} listener.
     *
     * <p>Called during shutdown or cleanup of embedded tooling, dry-run harnesses, or tests.
     *
     * @param sink the listener to remove (may be {@code null})
     * @return {@code true} if the listener was present and removed; {@code false} if {@code sink}
     *     was {@code null} or not registered
     */
    public static boolean removeAuditSink(AuditSink sink) {
        if (sink == null) {
            return false;
        }
        return AUDIT_LISTENERS.remove(sink);
    }

    /**
     * Returns an unmodifiable snapshot copy of all currently registered secondary
     * {@link AuditSink} listeners.
     *
     * <p>Called by diagnostics, tooling, or tests inspecting active audit fan-out listeners.
     *
     * @return an unmodifiable list containing the registered secondary listeners (never
     *     {@code null})
     */
    public static List<AuditSink> getAuditListeners() {
        return Collections.unmodifiableList(new ArrayList<>(AUDIT_LISTENERS));
    }

    /**
     * Removes all secondary {@link AuditSink} listeners.
     *
     * <p>Called during test teardown or agent reset. Does not modify the primary sink configured
     * via {@link #setAuditSink(AuditSink)}.
     */
    public static void clearAuditListeners() {
        AUDIT_LISTENERS.clear();
    }

    /**
     * Reports whether the current thread is executing inside an agent dispatch or
     * {@link #runAsAgent(Runnable)} block.
     *
     * <p>Used as a thread-local re-entrancy guard by {@link #onEnter}, {@link #onExit}, and agent
     * internals so instrumented JDK calls performed on behalf of the agent are skipped cleanly.
     *
     * @return {@code true} if the re-entrancy guard is active on the current thread; {@code false}
     *     otherwise
     */
    public static boolean isInAgent() {
        return Boolean.TRUE.equals(IN_AGENT.get());
    }

    /**
     * Executes an action with the thread-local re-entrancy guard enabled so any intercepted
     * methods called within {@code action} bypass rule dispatch.
     *
     * <p>Called by agent internals performing I/O or reflection (such as UDP socket sends) to
     * prevent infinite recursion. Nested calls preserve the outer guard state and only clear the
     * flag when the outermost {@code runAsAgent} frame exits.
     *
     * @param action the runnable to execute under the guard; {@code null} is a no-op
     */
    public static void runAsAgent(Runnable action) {
        if (action == null) {
            return;
        }
        if (isInAgent()) {
            action.run();
            return;
        }
        IN_AGENT.set(Boolean.TRUE);
        try {
            action.run();
        } finally {
            IN_AGENT.remove();
        }
    }

    /**
     * Method and constructor entry bridge invoked directly by Byte Buddy advice injected into
     * instrumented target bytecode.
     *
     * <p>Fast-paths immediately without allocating an {@link InvocationContext} when the active
     * registry is empty or {@link #isInAgent()} is already {@code true}. Otherwise sets the
     * re-entrancy guard, resolves matching handlers from {@link RuleRegistry}, binds each
     * handler's {@link RuleMetadata} onto the context, and invokes
     * {@link RuleHandler#onEnter(InvocationContext)}.
     *
     * <p>For handlers whose metadata is {@code AUDIT}, non-{@link Error},
     * non-{@link RuleBlockedException} throwables are caught and emitted as an {@code ERROR}
     * {@link AuditEvent}. Throwables from {@code BLOCK}/{@code INJECT} rules, handlers without
     * metadata, {@link Error}s, and {@link RuleBlockedException}s propagate to the caller.
     *
     * @param targetKey the canonical instrumentation target key resolved by Byte Buddy advice
     * @param targetClass the runtime declaring/target class of the intercepted member
     * @param signature the formatted method or constructor signature
     * @param self the receiver instance, or {@code null} for static methods and constructor entry
     * @param args the invocation arguments array (may be {@code null} or empty)
     * @throws Throwable any {@link RuleBlockedException}, {@link Error}, or non-{@code AUDIT}
     *     throwable raised by a matching rule handler
     */
    public static void onEnter(
            String targetKey,
            Class<?> targetClass,
            String signature,
            Object self,
            Object[] args) throws Throwable {
        dispatch(targetKey, targetClass, signature, self, args, null, null, false);
    }

    /**
     * Method and constructor exit bridge invoked directly by Byte Buddy advice injected into
     * instrumented target bytecode.
     *
     * <p>Applies the same fast-path short-circuit, re-entrancy guard, metadata binding, and
     * {@code AUDIT} failure isolation semantics as
     * {@link #onEnter(String, Class, String, Object, Object[])}, then invokes
     * {@link RuleHandler#onExit(InvocationContext)} for each matching handler.
     *
     * @param targetKey the canonical instrumentation target key resolved by Byte Buddy advice
     * @param targetClass the runtime declaring/target class of the intercepted member
     * @param signature the formatted method or constructor signature
     * @param self the receiver instance, or {@code null} for static methods
     * @param args the invocation arguments array (may be {@code null} or empty)
     * @param returnValue the original return value from the intercepted method (or {@code null}
     *     for {@code void}/constructor/throwing exits)
     * @param thrown the exception thrown by the intercepted method, or {@code null} on normal exit
     * @return the overridden value from {@link InvocationContext#returnValue()} if any handler
     *     called {@link InvocationContext#setReturnValue(Object)}; otherwise {@code returnValue}
     * @throws Throwable any {@link RuleBlockedException}, {@link Error}, or non-{@code AUDIT}
     *     throwable raised by a matching rule handler
     */
    public static Object onExit(
            String targetKey,
            Class<?> targetClass,
            String signature,
            Object self,
            Object[] args,
            Object returnValue,
            Throwable thrown) throws Throwable {
        return dispatch(targetKey, targetClass, signature, self, args, returnValue, thrown, true);
    }

    /**
     * Directly invokes a single handler's {@link RuleHandler#onEnter(InvocationContext)} callback
     * with its {@link RuleMetadata} bound onto {@code ctx}.
     *
     * <p>Called by unit tests and dry-run harnesses (such as {@code RuleDryRunService}) to run an
     * isolated handler outside bytecode dispatch. Restores the previous {@link RuleMetadata} in
     * a {@code finally} block. Unlike {@link #onEnter}, this helper does <em>not</em> set the
     * thread-local {@code IN_AGENT} guard and does <em>not</em> swallow {@code AUDIT} handler
     * exceptions.
     *
     * @param handler the rule handler to invoke; {@code null} is a no-op
     * @param ctx the invocation context to pass to the handler; {@code null} is a no-op
     * @throws Throwable any throwable raised by {@code handler.onEnter(ctx)}
     */
    public static void invokeEnter(RuleHandler handler, InvocationContext ctx) throws Throwable {
        invokeWithRule(handler, ctx, false);
    }

    /**
     * Directly invokes a single handler's {@link RuleHandler#onExit(InvocationContext)} callback
     * with its {@link RuleMetadata} bound onto {@code ctx}.
     *
     * <p>Called by unit tests and dry-run harnesses (such as {@code RuleDryRunService}) to run an
     * isolated handler outside bytecode dispatch. Restores the previous {@link RuleMetadata} in
     * a {@code finally} block. Unlike {@link #onExit}, this helper does <em>not</em> set the
     * thread-local {@code IN_AGENT} guard and does <em>not</em> swallow {@code AUDIT} handler
     * exceptions.
     *
     * @param handler the rule handler to invoke; {@code null} is a no-op
     * @param ctx the invocation context to pass to the handler; {@code null} is a no-op
     * @throws Throwable any throwable raised by {@code handler.onExit(ctx)}
     */
    public static void invokeExit(RuleHandler handler, InvocationContext ctx) throws Throwable {
        invokeWithRule(handler, ctx, true);
    }

    private static void invokeWithRule(RuleHandler handler, InvocationContext ctx, boolean exit) throws Throwable {
        if (handler == null || ctx == null) {
            return;
        }
        RuleMetadata previousRule = ctx.setCurrentRule(handler.metadata());
        try {
            if (exit) {
                handler.onExit(ctx);
            } else {
                handler.onEnter(ctx);
            }
        } finally {
            ctx.setCurrentRule(previousRule);
        }
    }

    private static void dispatchHandler(RuleHandler handler, InvocationContext ctx, boolean exit) throws Throwable {
        RuleMetadata meta = handler.metadata();
        RuleMetadata previousRule = ctx.setCurrentRule(meta);
        try {
            if (exit) {
                handler.onExit(ctx);
            } else {
                handler.onEnter(ctx);
            }
        } catch (Throwable t) {
            if (t instanceof Error || t instanceof RuleBlockedException || meta == null || !meta.isAudit()) {
                throw t;
            }
            ctx.audit("ERROR", "Handler error (" + t.getClass().getName() + "): " + t.getMessage());
        } finally {
            ctx.setCurrentRule(previousRule);
        }
    }

    private static Object dispatch(
            String targetKey,
            Class<?> targetClass,
            String signature,
            Object self,
            Object[] args,
            Object returnValue,
            Throwable thrown,
            boolean exit) throws Throwable {
        RuleRegistry snapshot = registry;
        if (snapshot.isEmpty() || isInAgent()) {
            return returnValue;
        }
        IN_AGENT.set(Boolean.TRUE);
        try {
            List<RuleHandler> handlers = snapshot.resolveHandlers(targetKey, targetClass, self);
            if (handlers == null || handlers.isEmpty()) {
                return returnValue;
            }
            InvocationContext ctx = new InvocationContext(
                    signature, targetClass, self, args, returnValue, thrown, DISPATCHING_AUDIT_SINK);
            for (RuleHandler handler : handlers) {
                if (handler == null) {
                    continue;
                }
                dispatchHandler(handler, ctx, exit);
            }
            if (exit && ctx.isReturnValueOverridden()) {
                return ctx.returnValue();
            }
            return returnValue;
        } finally {
            IN_AGENT.remove();
        }
    }
}
