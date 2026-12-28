package io.byterules.bootstrap;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Static runtime bridge invoked by instrumented bytecode on method entry and exit.
 *
 * <p>Provides thread-local re-entrancy protection ({@link #isInAgent()}), atomic
 * {@link RuleRegistry} lookup, {@link InvocationContext} construction, failure isolation for
 * {@code AUDIT} rules, and return-value override handling.
 */
public final class RuleDispatcher {

    private static final ThreadLocal<Boolean> IN_AGENT = new ThreadLocal<>();
    private static final AtomicReference<RuleRegistry> REGISTRY = new AtomicReference<>(RuleRegistry.empty());
    private static final AtomicReference<AuditSink> AUDIT_SINK = new AtomicReference<>(RuleDispatcher::defaultAudit);
    private static final CopyOnWriteArrayList<AuditSink> AUDIT_LISTENERS = new CopyOnWriteArrayList<>();
    private static final AuditSink DISPATCHING_AUDIT_SINK = new AuditSink() {
        @Override
        public void audit(String message) {
            AuditSink primary = AUDIT_SINK.get();
            if (primary != null) {
                try {
                    primary.audit(message);
                } catch (RuntimeException ex) {
                    reportAuditSinkFailure(ex, message);
                }
            }
            for (AuditSink listener : AUDIT_LISTENERS) {
                try {
                    listener.audit(message);
                } catch (RuntimeException ignored) {
                    // Secondary listener failures must not disrupt primary sink or rule enforcement.
                }
            }
        }

        @Override
        public void audit(AuditEvent event) {
            if (event == null) {
                return;
            }
            AuditSink primary = AUDIT_SINK.get();
            if (primary != null) {
                try {
                    primary.audit(event);
                } catch (RuntimeException ex) {
                    reportAuditSinkFailure(ex, event.format());
                }
            }
            for (AuditSink listener : AUDIT_LISTENERS) {
                try {
                    listener.audit(event);
                } catch (RuntimeException ignored) {
                    // Secondary listener failures must not disrupt primary sink or rule enforcement.
                }
            }
        }
    };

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

    private static void defaultAudit(String message) {
        System.err.println(message);
    }

    public static void setRegistry(RuleRegistry registry) {
        if (registry == null) {
            REGISTRY.set(RuleRegistry.empty());
        } else {
            REGISTRY.set(registry);
        }
    }

    public static RuleRegistry getRegistry() {
        return REGISTRY.get();
    }

    public static void setAuditSink(AuditSink auditSink) {
        if (auditSink == null) {
            AUDIT_SINK.set(RuleDispatcher::defaultAudit);
        } else {
            AUDIT_SINK.set(auditSink);
        }
    }

    public static AuditSink getAuditSink() {
        return AUDIT_SINK.get();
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

    static AuditSink effectiveAuditSink() {
        return DISPATCHING_AUDIT_SINK;
    }

    public static boolean isInAgent() {
        return Boolean.TRUE.equals(IN_AGENT.get());
    }

    public static void runAsAgent(Runnable action) {
        if (action == null) {
            return;
        }
        if (Boolean.TRUE.equals(IN_AGENT.get())) {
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

    private static Object dispatch(
            String targetKey,
            Class<?> targetClass,
            String signature,
            Object self,
            Object[] args,
            Object returnValue,
            Throwable thrown,
            boolean exit) throws Throwable {
        if (Boolean.TRUE.equals(IN_AGENT.get())) {
            return returnValue;
        }
        RuleRegistry snapshot = REGISTRY.get();
        if (snapshot == null || snapshot.isEmpty()) {
            return returnValue;
        }
        IN_AGENT.set(Boolean.TRUE);
        try {
            AuditSink sink = effectiveAuditSink();
            InvocationContext ctx;
            List<RuleHandler> handlers;
            if (snapshot.supportsContextFreeResolution()) {
                handlers = snapshot.resolveHandlers(targetKey, targetClass, self);
                if (handlers == null || handlers.isEmpty()) {
                    return returnValue;
                }
                ctx = new InvocationContext(
                        signature, targetClass, self, args, returnValue, thrown, sink);
            } else {
                ctx = new InvocationContext(
                        signature, targetClass, self, args, returnValue, thrown, sink);
                handlers = snapshot.resolveHandlers(targetKey, ctx);
            }
            if (handlers != null) {
                for (RuleHandler handler : handlers) {
                    if (handler == null) {
                        continue;
                    }
                    RuleMetadata meta = handler.metadata();
                    try {
                        invokeWithRule(handler, ctx, exit);
                    } catch (Throwable t) {
                        if (t instanceof Error) {
                            throw t;
                        }
                        if (t instanceof RuleBlockedException) {
                            throw t;
                        }
                        if (meta != null && meta.isAudit()) {
                            String bundleId = meta.getBundleId();
                            String ruleId = meta.getRuleId();
                            String errMsg = "Handler error (" + t.getClass().getName() + "): " + t.getMessage();
                            sink.audit(new AuditEvent(
                                    Instant.now(),
                                    bundleId,
                                    ruleId,
                                    "ERROR",
                                    ctx.signature(),
                                    ctx.currentUser(),
                                    errMsg));
                            continue;
                        }
                        throw t;
                    }
                }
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
