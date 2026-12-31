package io.byterules.bootstrap;

import java.time.Instant;
import java.util.Locale;

/**
 * Per-invocation execution context created by {@link RuleDispatcher} for a single intercepted
 * method or constructor call (or constructed directly by unit tests and dry-run harnesses).
 *
 * <p>Holds call details ({@link #signature()}, {@link #targetClass()}, {@link #self()},
 * {@link #args()}, {@link #returnValue()}, {@link #thrown()}) along with return-value override
 * tracking, active {@link RuleMetadata}, and structured {@link #audit(String)} /
 * {@link #enforce()} support. Request- and thread-scoped metadata is managed separately by
 * {@link RuleContext} and exposed via {@link #ruleContext()}.
 *
 * <p>Most read accessors are exposed in both fluent style (for Java handlers and concise scripts)
 * and JavaBeans {@code get*} style (for JEXL property access).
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

    /**
     * Creates an entry-phase invocation context using the global {@link RuleDispatcher} audit sink.
     *
     * <p>Convenience overload typically used by unit tests and standalone handler harnesses.
     *
     * @param signature the intercepted method or constructor signature ({@code null} normalizes to
     *     {@code ""})
     * @param self the receiver instance, or {@code null} for static methods and constructor entry
     * @param args the invocation arguments ({@code null} normalizes to an empty array)
     */
    public InvocationContext(String signature, Object self, Object[] args) {
        this(signature, null, self, args, null, null, null);
    }

    /**
     * Creates an exit-phase invocation context using the global {@link RuleDispatcher} audit sink.
     *
     * <p>Convenience overload typically used by unit tests and standalone handler harnesses.
     *
     * @param signature the intercepted method or constructor signature ({@code null} normalizes to
     *     {@code ""})
     * @param self the receiver instance, or {@code null} for static methods
     * @param args the invocation arguments ({@code null} normalizes to an empty array)
     * @param returnValue the original return value (may be {@code null})
     * @param thrown the exception thrown by the target method, or {@code null} on normal exit
     */
    public InvocationContext(String signature, Object self, Object[] args, Object returnValue, Throwable thrown) {
        this(signature, null, self, args, returnValue, thrown, null);
    }

    /**
     * Creates an invocation context with an explicit {@link AuditSink} and no target class.
     *
     * <p>Convenience overload used by unit tests and dry-run harnesses capturing emitted audit
     * events locally.
     *
     * @param signature the intercepted method or constructor signature ({@code null} normalizes to
     *     {@code ""})
     * @param self the receiver instance, or {@code null} for static methods and constructor entry
     * @param args the invocation arguments ({@code null} normalizes to an empty array)
     * @param returnValue the original return value (may be {@code null})
     * @param thrown the exception thrown by the target method, or {@code null} on normal exit
     * @param auditSink the sink receiving audit events; {@code null} falls back to the global
     *     {@link RuleDispatcher} dispatching sink
     */
    public InvocationContext(
            String signature,
            Object self,
            Object[] args,
            Object returnValue,
            Throwable thrown,
            AuditSink auditSink) {
        this(signature, null, self, args, returnValue, thrown, auditSink);
    }

    /**
     * Creates a full invocation context including target class metadata and an explicit audit sink.
     *
     * <p>Invoked directly by {@link RuleDispatcher} during intercepted bytecode dispatch and by
     * dry-run harnesses simulating real invocations.
     *
     * @param signature the intercepted method or constructor signature ({@code null} normalizes to
     *     {@code ""})
     * @param targetClass the declaring/target class of the intercepted member (may be {@code null})
     * @param self the receiver instance, or {@code null} for static methods and constructor entry
     * @param args the invocation arguments ({@code null} normalizes to an empty array)
     * @param returnValue the original return value (may be {@code null})
     * @param thrown the exception thrown by the target method, or {@code null} on normal exit
     * @param auditSink the sink receiving audit events; {@code null} falls back to the global
     *     {@link RuleDispatcher} dispatching sink
     */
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

    /**
     * Returns the intercepted method or constructor signature.
     *
     * <p>Fluent accessor for Java rule handlers and scripts.
     *
     * @return the signature string, or {@code ""} if unspecified (never {@code null})
     */
    public String signature() {
        return signature;
    }

    /**
     * Returns the intercepted method or constructor signature.
     *
     * <p>JavaBeans getter alias for {@link #signature()}, enabling {@code ctx.signature} property
     * access in JEXL expressions.
     *
     * @return the signature string, or {@code ""} if unspecified (never {@code null})
     */
    public String getSignature() {
        return signature;
    }

    /**
     * Returns the runtime declaring/target class of the intercepted member.
     *
     * <p>Fluent accessor for Java rule handlers and scripts.
     *
     * @return the target class, or {@code null} if constructed without one
     */
    public Class<?> targetClass() {
        return targetClass;
    }

    /**
     * Returns the runtime declaring/target class of the intercepted member.
     *
     * <p>JavaBeans getter alias for {@link #targetClass()}, enabling {@code ctx.targetClass}
     * property access in JEXL expressions.
     *
     * @return the target class, or {@code null} if constructed without one
     */
    public Class<?> getTargetClass() {
        return targetClass;
    }

    /**
     * Returns the receiver object ({@code this}) on which the intercepted member was invoked.
     *
     * <p>Fluent accessor for Java rule handlers and scripts. Always {@code null} for static
     * methods and constructor {@code onEnter} callbacks.
     *
     * @return the receiver instance, or {@code null} if static or not yet constructed
     */
    public Object self() {
        return self;
    }

    /**
     * Returns the receiver object ({@code this}) on which the intercepted member was invoked.
     *
     * <p>JavaBeans getter alias for {@link #self()}, enabling {@code ctx.self} property access in
     * JEXL expressions.
     *
     * @return the receiver instance, or {@code null} if static or not yet constructed
     */
    public Object getSelf() {
        return self;
    }

    /**
     * Returns the raw array of invocation arguments passed to the intercepted member.
     *
     * <p>Fluent accessor for Java rule handlers and scripts.
     *
     * @return the arguments array (never {@code null}; empty when no arguments were passed)
     */
    public Object[] args() {
        return args;
    }

    /**
     * Returns the raw array of invocation arguments passed to the intercepted member.
     *
     * <p>JavaBeans getter alias for {@link #args()}, enabling {@code ctx.args} property access in
     * JEXL expressions.
     *
     * @return the arguments array (never {@code null}; empty when no arguments were passed)
     */
    public Object[] getArgs() {
        return args;
    }

    /**
     * Returns the number of arguments passed to the intercepted member.
     *
     * @return the argument count ({@code >= 0})
     */
    public int argCount() {
        return args.length;
    }

    /**
     * Returns the argument at the specified zero-based index, cast unchecked to {@code T}.
     *
     * <p>Called by rule handlers that require the argument to exist and fail loudly on missing
     * indices. Prefer {@link #argOrNull(int)} or {@link #argAs(int, Class)} for defensive access.
     *
     * @param <T> the expected argument type
     * @param index the zero-based argument index
     * @return the argument at {@code index} (may be {@code null})
     * @throws IndexOutOfBoundsException if {@code index < 0} or {@code index >= argCount()}
     */
    @SuppressWarnings("unchecked")
    public <T> T arg(int index) {
        if (index < 0 || index >= args.length) {
            throw new IndexOutOfBoundsException("Argument index " + index + " out of bounds for length " + args.length);
        }
        return (T) args[index];
    }

    /**
     * Safely returns the argument at the specified zero-based index without throwing on out-of-bounds
     * indices.
     *
     * @param index the zero-based argument index
     * @return the argument value, or {@code null} if {@code index} is out of bounds or the argument
     *     is {@code null}
     */
    public Object argOrNull(int index) {
        if (index < 0 || index >= args.length) {
            return null;
        }
        return args[index];
    }

    /**
     * Reports whether at least {@code minCount} arguments were passed to the intercepted call.
     *
     * @param minCount the minimum expected argument count
     * @return {@code true} if {@link #argCount()} {@code >= minCount}; {@code false} otherwise
     */
    public boolean hasArgs(int minCount) {
        return args.length >= minCount;
    }

    /**
     * Returns the string representation of the argument at the given zero-based index.
     *
     * @param index the zero-based argument index
     * @return {@link String#valueOf(Object)} for the argument, or {@code ""} if {@code index} is
     *     out of bounds or the argument is {@code null}
     */
    public String argString(int index) {
        Object value = argOrNull(index);
        if (value == null) {
            return "";
        }
        return String.valueOf(value);
    }

    /**
     * Returns the lower-case ({@link Locale#ROOT}) string representation of the argument at the
     * given zero-based index.
     *
     * @param index the zero-based argument index
     * @return the lower-case argument text, or {@code ""} if {@code index} is out of bounds or
     *     the argument is {@code null}
     */
    public String argStringLower(int index) {
        String value = argString(index);
        if (value.isEmpty()) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the argument at the given zero-based index if it is an instance of {@code type}.
     *
     * @param <T> the expected argument type
     * @param index the zero-based argument index
     * @param type the target class to check and cast to (may be {@code null})
     * @return the typed argument value, or {@code null} if {@code type} is {@code null},
     *     {@code index} is out of bounds, or the value is {@code null} or not an instance of
     *     {@code type}
     */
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

    /**
     * Converts the argument at the given zero-based index to a {@code long}.
     *
     * <p>Accepts {@link Number} instances (via {@link Number#longValue()}) or trimmed decimal
     * {@link CharSequence} values (via {@link Long#parseLong(String)}).
     *
     * @param index the zero-based argument index
     * @param defaultValue fallback value when the argument is missing or not convertible
     * @return the converted {@code long} value, or {@code defaultValue} if conversion fails
     */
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

    /**
     * Converts the argument at the given zero-based index to a {@code double}.
     *
     * <p>Accepts {@link Number} instances (via {@link Number#doubleValue()}) or trimmed decimal
     * {@link CharSequence} values (via {@link Double#parseDouble(String)}).
     *
     * @param index the zero-based argument index
     * @param defaultValue fallback value when the argument is missing or not convertible
     * @return the converted {@code double} value, or {@code defaultValue} if conversion fails
     */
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

    /**
     * Returns the current return value associated with this invocation (original or overridden).
     *
     * <p>Fluent accessor for Java rule handlers and scripts during {@code onExit}.
     *
     * @return the return value, or {@code null} for {@code onEnter}, {@code void} methods,
     *     constructors, throwing exits, or {@code null} returns
     */
    public Object returnValue() {
        return returnValue;
    }

    /**
     * Returns the current return value associated with this invocation (original or overridden).
     *
     * <p>JavaBeans getter alias for {@link #returnValue()}, enabling {@code ctx.returnValue}
     * property access in JEXL expressions.
     *
     * @return the return value (may be {@code null})
     */
    public Object getReturnValue() {
        return returnValue;
    }

    /**
     * Returns the current return value if it is an instance of {@code type}.
     *
     * @param <T> the expected return type
     * @param type the target class to check and cast to (may be {@code null})
     * @return the typed return value, or {@code null} if {@code type} is {@code null} or the return
     *     value is {@code null} or not an instance of {@code type}
     */
    public <T> T returnValueAs(Class<T> type) {
        if (type == null || !type.isInstance(returnValue)) {
            return null;
        }
        return type.cast(returnValue);
    }

    /**
     * Replaces the return value to be returned from an intercepted non-throwing method exit.
     *
     * <p>Called by {@code onExit} handlers (such as redaction or fault-injection rules). Every
     * call increments {@link #returnValueOverrideCount()} and marks
     * {@link #isReturnValueOverridden()} as {@code true}, including when overriding explicitly
     * with {@code null}. {@link RuleDispatcher#onExit} inspects these flags and returns the
     * overridden value back to the Byte Buddy advice.
     *
     * @param returnValue the replacement return value (may be {@code null})
     */
    public void setReturnValue(Object returnValue) {
        this.returnValue = returnValue;
        this.returnValueOverrideCount++;
    }

    /**
     * Reports whether {@link #setReturnValue(Object)} has been called at least once on this
     * context.
     *
     * @return {@code true} if the return value was overridden; {@code false} otherwise
     */
    public boolean isReturnValueOverridden() {
        return returnValueOverrideCount > 0;
    }

    /**
     * Returns the number of times {@link #setReturnValue(Object)} has been called on this context.
     *
     * @return the override count ({@code >= 0})
     */
    public int returnValueOverrideCount() {
        return returnValueOverrideCount;
    }

    /**
     * Returns the exception thrown by the intercepted method, if it exited exceptionally.
     *
     * <p>Fluent accessor for Java rule handlers and scripts during {@code onExit}.
     *
     * @return the thrown {@link Throwable}, or {@code null} on normal exit or {@code onEnter}
     */
    public Throwable thrown() {
        return thrown;
    }

    /**
     * Returns the exception thrown by the intercepted method, if it exited exceptionally.
     *
     * <p>JavaBeans getter alias for {@link #thrown()}, enabling {@code ctx.thrown} property access
     * in JEXL expressions.
     *
     * @return the thrown {@link Throwable}, or {@code null} on normal exit or {@code onEnter}
     */
    public Throwable getThrown() {
        return thrown;
    }

    /**
     * Returns the non-owning thread-backed {@link RuleContext} view for the current thread.
     *
     * <p>Fluent accessor delegating to {@link RuleContext#current()}.
     *
     * @return the current thread's {@link RuleContext} view (never {@code null})
     */
    public RuleContext ruleContext() {
        return RuleContext.current();
    }

    /**
     * Returns the non-owning thread-backed {@link RuleContext} view for the current thread.
     *
     * <p>JavaBeans getter alias for {@link #ruleContext()}, enabling {@code ctx.ruleContext}
     * property access in JEXL expressions.
     *
     * @return the current thread's {@link RuleContext} view (never {@code null})
     */
    public RuleContext getRuleContext() {
        return RuleContext.current();
    }

    /**
     * Returns the {@link RuleMetadata} bound to the currently executing handler.
     *
     * <p>Fluent accessor for Java rule handlers and scripts.
     *
     * @return the active {@link RuleMetadata}, or {@code null} if no metadata is bound
     */
    public RuleMetadata rule() {
        return currentRule;
    }

    /**
     * Returns the {@link RuleMetadata} bound to the currently executing handler.
     *
     * <p>JavaBeans getter alias for {@link #rule()}, enabling {@code ctx.rule} property access in
     * JEXL expressions.
     *
     * @return the active {@link RuleMetadata}, or {@code null} if no metadata is bound
     */
    public RuleMetadata getRule() {
        return currentRule;
    }

    /**
     * Binds the active {@link RuleMetadata} for the duration of a handler invocation.
     *
     * <p>Called by {@link RuleDispatcher} (both bytecode dispatch and
     * {@code invokeEnter}/{@code invokeExit}) before invoking a handler, which then restores the
     * returned previous metadata in a {@code finally} block.
     *
     * @param rule the metadata to bind (may be {@code null})
     * @return the previously bound {@link RuleMetadata}, or {@code null} if none was bound
     */
    public RuleMetadata setCurrentRule(RuleMetadata rule) {
        RuleMetadata previous = this.currentRule;
        this.currentRule = rule;
        return previous;
    }

    /**
     * Returns the user principal from the current thread's {@link RuleContext}.
     *
     * <p>Delegates to {@link RuleContext#current()}{@code .}{@link RuleContext#getUser() getUser()}.
     *
     * @return the current user string, or {@code null} if unset
     */
    public String currentUser() {
        return RuleContext.current().getUser();
    }

    /**
     * Emits a structured {@link AuditEvent} using the active rule's action (or {@code AUDIT} when
     * no rule metadata is bound).
     *
     * @param msg the audit message to record
     */
    public void audit(String msg) {
        String action = RuleMetadata.ACTION_AUDIT;
        if (currentRule != null && currentRule.getAction() != null) {
            action = currentRule.getAction();
        }
        audit(action, msg);
    }

    /**
     * Emits a structured {@link AuditEvent} with an explicit action label and message, enriched
     * with the active rule ID, current timestamp, signature, and {@link #currentUser()}.
     *
     * @param action the event action label (for example, {@code AUDIT}, {@code BLOCK},
     *     {@code INJECT}, or {@code ERROR})
     * @param msg the audit message to record
     */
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

    /**
     * Sends a pre-built structured {@link AuditEvent} to this context's configured
     * {@link AuditSink}.
     *
     * @param event the event to emit; {@code null} is ignored
     */
    public void audit(AuditEvent event) {
        if (event != null) {
            auditSink.audit(event);
        }
    }

    /**
     * Enforces the active rule using its configured default message (or {@code "Rule violation"}
     * if no rule metadata is bound).
     *
     * <p>Delegates to {@link #enforce(String) enforce(null)}.
     *
     * @throws RuleBlockedException if the active rule is enforced in blocking mode
     */
    public void enforce() {
        enforce(null);
    }

    /**
     * Enforces the active rule according to its configured action mode:
     * <ul>
     *   <li>When {@link RuleMetadata#isAudit()} is {@code true}, emits an {@code AUDIT} event and
     *       returns normally.</li>
     *   <li>When {@link RuleMetadata#isInject()} is {@code true}, emits an {@code INJECT} event and
     *       returns normally.</li>
     *   <li>Otherwise (for {@code BLOCK} rules or when no rule metadata is bound), emits a
     *       {@code BLOCK} event—catching any {@link RuntimeException} from the audit sink so it
     *       cannot mask enforcement—and throws {@link RuleBlockedException}.</li>
     * </ul>
     *
     * @param customMessage optional message overriding the rule's default message; {@code null} or
     *     blank falls back to {@link RuleMetadata#getEffectiveMessage()} or
     *     {@code "Rule violation"}
     * @throws RuleBlockedException if the active rule is enforced in blocking mode
     */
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
