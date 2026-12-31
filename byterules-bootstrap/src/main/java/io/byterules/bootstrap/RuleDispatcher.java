package io.byterules.bootstrap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Static runtime bridge invoked by instrumented bytecode on method entry and exit.
 *
 * <p>Provides thread-local re-entrancy protection ({@link #isInAgent()}), volatile
 * {@link RuleRegistry} lookup, {@link InvocationContext} construction, failure isolation for
 * {@code AUDIT} rules, and return-value override handling.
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

    public static void setRegistry(RuleRegistry newRegistry) {
        if (newRegistry == null) {
            registry = RuleRegistry.empty();
        } else {
            registry = newRegistry;
        }
    }

    public static RuleRegistry getRegistry() {
        return registry;
    }

    public static void setAuditSink(AuditSink newAuditSink) {
        if (newAuditSink == null) {
            auditSink = DEFAULT_AUDIT_SINK;
        } else {
            auditSink = newAuditSink;
        }
    }

    public static AuditSink getAuditSink() {
        return auditSink;
    }

    public static void addAuditSink(AuditSink sink) {
        if (sink != null) {
            AUDIT_LISTENERS.addIfAbsent(sink);
        }
    }

    public static boolean removeAuditSink(AuditSink sink) {
        if (sink == null) {
            return false;
        }
        return AUDIT_LISTENERS.remove(sink);
    }

    public static List<AuditSink> getAuditListeners() {
        return Collections.unmodifiableList(new ArrayList<>(AUDIT_LISTENERS));
    }

    public static void clearAuditListeners() {
        AUDIT_LISTENERS.clear();
    }

    public static boolean isInAgent() {
        return Boolean.TRUE.equals(IN_AGENT.get());
    }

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

    public static void onEnter(
            String targetKey,
            Class<?> targetClass,
            String signature,
            Object self,
            Object[] args) throws Throwable {
        dispatch(targetKey, targetClass, signature, self, args, null, null, false);
    }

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

    public static void invokeEnter(RuleHandler handler, InvocationContext ctx) throws Throwable {
        invokeWithRule(handler, ctx, false);
    }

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
