package io.byterules.bootstrap;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Static runtime bridge invoked by instrumented bytecode on method entry and exit.
 *
 * <p>Provides thread-local re-entrancy protection ({@link #isInAgent()}), atomic
 * {@link RuleRegistry} lookup, {@link InvocationContext} construction, and return-value
 * override handling.
 */
public final class RuleDispatcher {

    private static final ThreadLocal<Boolean> IN_AGENT = new ThreadLocal<Boolean>();
    private static final AtomicReference<RuleRegistry> REGISTRY = new AtomicReference<RuleRegistry>(RuleRegistry.empty());
    private static final AtomicReference<AuditSink> AUDIT_SINK = new AtomicReference<AuditSink>(RuleDispatcher::defaultAudit);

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
        onEnter(signature, signature, self, args);
    }

    public static void onEnter(String targetKey, String signature, Object self, Object[] args) throws Throwable {
        if (Boolean.TRUE.equals(IN_AGENT.get())) {
            return;
        }
        RuleRegistry snapshot = REGISTRY.get();
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }
        IN_AGENT.set(Boolean.TRUE);
        try {
            InvocationContext ctx = new InvocationContext(signature, self, args, null, null, AUDIT_SINK.get());
            List<RuleHandler> handlers = snapshot.resolveHandlers(targetKey, ctx);
            if (handlers != null) {
                for (RuleHandler handler : handlers) {
                    handler.onEnter(ctx);
                }
            }
        } finally {
            IN_AGENT.set(Boolean.FALSE);
        }
    }

    public static Object onExit(String signature, Object self, Object[] args, Object returnValue, Throwable thrown)
            throws Throwable {
        return onExit(signature, signature, self, args, returnValue, thrown);
    }

    public static Object onExit(
            String targetKey,
            String signature,
            Object self,
            Object[] args,
            Object returnValue,
            Throwable thrown) throws Throwable {
        if (Boolean.TRUE.equals(IN_AGENT.get())) {
            return returnValue;
        }
        RuleRegistry snapshot = REGISTRY.get();
        if (snapshot == null || snapshot.isEmpty()) {
            return returnValue;
        }
        IN_AGENT.set(Boolean.TRUE);
        try {
            InvocationContext ctx = new InvocationContext(signature, self, args, returnValue, thrown, AUDIT_SINK.get());
            List<RuleHandler> handlers = snapshot.resolveHandlers(targetKey, ctx);
            if (handlers != null) {
                for (RuleHandler handler : handlers) {
                    handler.onExit(ctx);
                }
            }
            if (ctx.isReturnValueOverridden()) {
                return ctx.returnValue();
            }
            return returnValue;
        } finally {
            IN_AGENT.set(Boolean.FALSE);
        }
    }
}
