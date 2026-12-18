package io.byterules.bootstrap;

import java.time.Instant;
import java.util.List;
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

    public static boolean isInAgent() {
        return Boolean.TRUE.equals(IN_AGENT.get());
    }

    public static void onEnter(String signature, Object self, Object[] args) throws Throwable {
        onEnter(signature, null, signature, self, args);
    }

    public static void onEnter(String targetKey, String signature, Object self, Object[] args) throws Throwable {
        onEnter(targetKey, null, signature, self, args);
    }

    public static void onEnter(
            String targetKey,
            Class<?> targetClass,
            String signature,
            Object self,
            Object[] args) throws Throwable {
        dispatch(targetKey, targetClass, signature, self, args, null, null, false);
    }

    public static Object onExit(String signature, Object self, Object[] args, Object returnValue, Throwable thrown)
            throws Throwable {
        return onExit(signature, null, signature, self, args, returnValue, thrown);
    }

    public static Object onExit(
            String targetKey,
            String signature,
            Object self,
            Object[] args,
            Object returnValue,
            Throwable thrown) throws Throwable {
        return onExit(targetKey, null, signature, self, args, returnValue, thrown);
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
            AuditSink sink = AUDIT_SINK.get();
            InvocationContext ctx = new InvocationContext(
                    signature, targetClass, self, args, returnValue, thrown, sink);
            List<RuleHandler> handlers = snapshot.resolveHandlers(targetKey, ctx);
            if (handlers != null) {
                for (RuleHandler handler : handlers) {
                    if (handler == null) {
                        continue;
                    }
                    RuleMetadata meta = handler.metadata();
                    RuleMetadata previousRule = ctx.setCurrentRule(meta);
                    try {
                        if (exit) {
                            handler.onExit(ctx);
                        } else {
                            handler.onEnter(ctx);
                        }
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
                    } finally {
                        ctx.setCurrentRule(previousRule);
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
