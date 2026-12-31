package io.byterules.bootstrap;

import java.time.Instant;
import java.util.Locale;

/**
 * Per-invocation execution context created by {@link RuleDispatcher} for a single intercepted
 * method or constructor call.
 *
 * <p>Holds call details ({@link #signature()}, {@link #targetClass()}, {@link #self()},
 * {@link #args()}, {@link #returnValue()}, {@link #thrown()}) along with return-value override
 * tracking, active {@link RuleMetadata}, and structured {@link #audit(String)} /
 * {@link #enforce()} support. Request- and thread-scoped metadata is managed separately by
 * {@link RuleContext} and exposed via {@link #ruleContext()}.
 */
public final class InvocationContext {

    private static final Object[] EMPTY_ARGS = new Object[0];

    private final String signature;
    private final Class<?> targetClass;
    private final Object self;
    private final Object[] args;
    private Object returnValue;
    private int returnValueOverrideCount;
    private final Throwable thrown;
    private final AuditSink auditSink;
    private RuleMetadata currentRule;

    public InvocationContext(String signature, Object self, Object[] args) {
        this(signature, null, self, args, null, null, null);
    }

    public InvocationContext(String signature, Object self, Object[] args, Object returnValue, Throwable thrown) {
        this(signature, null, self, args, returnValue, thrown, null);
    }

    public InvocationContext(
            String signature,
            Object self,
            Object[] args,
            Object returnValue,
            Throwable thrown,
            AuditSink auditSink) {
        this(signature, null, self, args, returnValue, thrown, auditSink);
    }

    public InvocationContext(
            String signature,
            Class<?> targetClass,
            Object self,
            Object[] args,
            Object returnValue,
            Throwable thrown,
            AuditSink auditSink) {
        if (signature == null) {
            this.signature = "";
        } else {
            this.signature = signature;
        }
        this.targetClass = targetClass;
        this.self = self;
        if (args == null) {
            this.args = EMPTY_ARGS;
        } else {
            this.args = args;
        }
        this.returnValue = returnValue;
        this.returnValueOverrideCount = 0;
        this.thrown = thrown;
        if (auditSink == null) {
            this.auditSink = RuleDispatcher.DISPATCHING_AUDIT_SINK;
        } else {
            this.auditSink = auditSink;
        }
    }

    public String signature() {
        return signature;
    }

    public String getSignature() {
        return signature;
    }

    public Class<?> targetClass() {
        return targetClass;
    }

    public Class<?> getTargetClass() {
        return targetClass;
    }

    public Object self() {
        return self;
    }

    public Object getSelf() {
        return self;
    }

    public Object[] args() {
        return args;
    }

    public Object[] getArgs() {
        return args;
    }

    public int argCount() {
        return args.length;
    }

    @SuppressWarnings("unchecked")
    public <T> T arg(int index) {
        if (index < 0 || index >= args.length) {
            throw new IndexOutOfBoundsException("Argument index " + index + " out of bounds for length " + args.length);
        }
        return (T) args[index];
    }

    public Object argOrNull(int index) {
        if (index < 0 || index >= args.length) {
            return null;
        }
        return args[index];
    }

    public boolean hasArgs(int minCount) {
        return args.length >= minCount;
    }

    public String argString(int index) {
        Object value = argOrNull(index);
        if (value == null) {
            return "";
        }
        return String.valueOf(value);
    }

    public String argStringLower(int index) {
        String value = argString(index);
        if (value.isEmpty()) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT);
    }

    public <T> T argAs(int index, Class<T> type) {
        if (type == null) {
            return null;
        }
        Object value = argOrNull(index);
        if (!type.isInstance(value)) {
            return null;
        }
        return type.cast(value);
    }

    public long argLong(int index, long defaultValue) {
        Object value = argOrNull(index);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        String trimmed = trimmedCharSequenceArg(value);
        if (trimmed == null) {
            return defaultValue;
        }
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    public double argDouble(int index, double defaultValue) {
        Object value = argOrNull(index);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        String trimmed = trimmedCharSequenceArg(value);
        if (trimmed == null) {
            return defaultValue;
        }
        try {
            return Double.parseDouble(trimmed);
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    private static String trimmedCharSequenceArg(Object value) {
        if (!(value instanceof CharSequence)) {
            return null;
        }
        String trimmed = value.toString().trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed;
    }

    public Object returnValue() {
        return returnValue;
    }

    public Object getReturnValue() {
        return returnValue;
    }

    public <T> T returnValueAs(Class<T> type) {
        if (type == null || !type.isInstance(returnValue)) {
            return null;
        }
        return type.cast(returnValue);
    }

    public void setReturnValue(Object returnValue) {
        this.returnValue = returnValue;
        this.returnValueOverrideCount++;
    }

    public boolean isReturnValueOverridden() {
        return returnValueOverrideCount > 0;
    }

    public int returnValueOverrideCount() {
        return returnValueOverrideCount;
    }

    public Throwable thrown() {
        return thrown;
    }

    public Throwable getThrown() {
        return thrown;
    }

    public RuleContext ruleContext() {
        return RuleContext.current();
    }

    public RuleContext getRuleContext() {
        return RuleContext.current();
    }

    public RuleMetadata rule() {
        return currentRule;
    }

    public RuleMetadata getRule() {
        return currentRule;
    }

    public RuleMetadata setCurrentRule(RuleMetadata rule) {
        RuleMetadata previous = this.currentRule;
        this.currentRule = rule;
        return previous;
    }

    public String currentUser() {
        return RuleContext.current().getUser();
    }

    public void audit(String msg) {
        String action = RuleMetadata.ACTION_AUDIT;
        if (currentRule != null && currentRule.getAction() != null) {
            action = currentRule.getAction();
        }
        audit(action, msg);
    }

    public void audit(String action, String msg) {
        String bundleId = null;
        String ruleId = null;
        if (currentRule != null) {
            bundleId = currentRule.getBundleId();
            ruleId = currentRule.getRuleId();
        }
        AuditEvent event = new AuditEvent(
                Instant.now(),
                bundleId,
                ruleId,
                action,
                signature,
                currentUser(),
                msg);
        audit(event);
    }

    public void audit(AuditEvent event) {
        if (event != null) {
            auditSink.audit(event);
        }
    }

    public void enforce() {
        enforce(null);
    }

    public void enforce(String customMessage) {
        String resolvedMessage = resolveEnforceMessage(customMessage);
        if (currentRule != null && currentRule.isAudit()) {
            audit(RuleMetadata.ACTION_AUDIT, resolvedMessage);
            return;
        }
        if (currentRule != null && currentRule.isInject()) {
            audit(RuleMetadata.ACTION_INJECT, resolvedMessage);
            return;
        }
        try {
            audit(RuleMetadata.ACTION_BLOCK, resolvedMessage);
        } catch (RuntimeException ex) {
            try {
                System.err.println(
                        "[ByteRules] AuditSink failure during enforce (" + ex.getClass().getName() + "): "
                                + ex.getMessage());
            } catch (RuntimeException ignored) {
                // Never let audit sink failure replace RuleBlockedException.
            }
        }
        String bundleId = null;
        String ruleId = null;
        if (currentRule != null) {
            bundleId = currentRule.getBundleId();
            ruleId = currentRule.getRuleId();
        }
        throw new RuleBlockedException(bundleId, ruleId, resolvedMessage);
    }

    private String resolveEnforceMessage(String customMessage) {
        if (customMessage != null && !customMessage.trim().isEmpty()) {
            return customMessage;
        }
        if (currentRule != null) {
            return currentRule.getEffectiveMessage();
        }
        return "Rule violation";
    }
}
