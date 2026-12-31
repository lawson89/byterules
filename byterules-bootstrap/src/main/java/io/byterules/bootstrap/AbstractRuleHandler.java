package io.byterules.bootstrap;

/**
 * Optional base class for Java {@link RuleHandler} implementations providing concise,
 * null-safe argument accessors, return-value casting, enforcement, and audit helpers.
 *
 * <p>Custom {@code .java} rule handlers compiled dynamically by the agent (or via standard
 * {@code javac}) typically extend this class and expose a public no-arg constructor.
 * Every helper tolerates a {@code null} {@link InvocationContext} by returning a safe fallback
 * value or performing a no-op.
 */
public abstract class AbstractRuleHandler implements RuleHandler {

    /**
     * Constructs a new rule handler instance.
     *
     * <p>Invoked implicitly by subclass no-arg constructors when the agent or a dry-run harness
     * instantiates a compiled Java rule handler.
     */
    protected AbstractRuleHandler() {
    }

    /**
     * Safely retrieves the argument at the given zero-based index from the invocation context.
     *
     * <p>Called by subclass handlers in {@link #onEnter(InvocationContext)} or
     * {@link #onExit(InvocationContext)} when reading an optional or variably sized argument list.
     *
     * @param ctx the current invocation context (may be {@code null})
     * @param index the zero-based argument index
     * @return the argument value, or {@code null} if {@code ctx} is {@code null} or {@code index}
     *     is out of bounds
     */
    protected Object argOrNull(InvocationContext ctx, int index) {
        if (ctx == null) {
            return null;
        }
        return ctx.argOrNull(index);
    }

    /**
     * Safely retrieves the string representation of the argument at the given zero-based index.
     *
     * <p>Called by subclass handlers that inspect textual parameters without manual null or
     * bounds checks.
     *
     * @param ctx the current invocation context (may be {@code null})
     * @param index the zero-based argument index
     * @return {@link String#valueOf(Object)} for the argument, or {@code ""} if {@code ctx} is
     *     {@code null}, {@code index} is out of bounds, or the argument is {@code null}
     */
    protected String argString(InvocationContext ctx, int index) {
        if (ctx == null) {
            return "";
        }
        return ctx.argString(index);
    }

    /**
     * Safely retrieves the lower-case ({@link java.util.Locale#ROOT}) string representation of the
     * argument at the given zero-based index.
     *
     * <p>Called by subclass handlers performing case-insensitive string matching on arguments.
     *
     * @param ctx the current invocation context (may be {@code null})
     * @param index the zero-based argument index
     * @return the lower-case argument text, or {@code ""} if {@code ctx} is {@code null},
     *     {@code index} is out of bounds, or the argument is {@code null}
     */
    protected String argStringLower(InvocationContext ctx, int index) {
        if (ctx == null) {
            return "";
        }
        return ctx.argStringLower(index);
    }

    /**
     * Safely retrieves the argument at the given zero-based index cast to the requested type.
     *
     * <p>Called by subclass handlers expecting a specific argument type. Note: when compiling
     * {@code .java} rule handlers with Janino, add an explicit cast on the call site
     * (for example, {@code (Map) argAs(ctx, 0, Map.class)}).
     *
     * @param <T> the expected argument type
     * @param ctx the current invocation context (may be {@code null})
     * @param index the zero-based argument index
     * @param type the target class to check and cast to (may be {@code null})
     * @return the typed argument value, or {@code null} if {@code ctx} is {@code null},
     *     {@code type} is {@code null}, {@code index} is out of bounds, or the value is not an
     *     instance of {@code type}
     */
    protected <T> T argAs(InvocationContext ctx, int index, Class<T> type) {
        if (ctx == null) {
            return null;
        }
        return ctx.argAs(index, type);
    }

    /**
     * Safely parses the argument at the given zero-based index as a {@code long}.
     *
     * <p>Called by subclass handlers inspecting numeric thresholds, IDs, or counts. Accepts
     * {@link Number} instances or trimmed decimal {@link CharSequence} values.
     *
     * @param ctx the current invocation context (may be {@code null})
     * @param index the zero-based argument index
     * @param defaultValue the fallback value when conversion is not possible
     * @return the converted {@code long} value, or {@code defaultValue} if {@code ctx} is
     *     {@code null}, {@code index} is out of bounds, or the value cannot be converted
     */
    protected long argLong(InvocationContext ctx, int index, long defaultValue) {
        if (ctx == null) {
            return defaultValue;
        }
        return ctx.argLong(index, defaultValue);
    }

    /**
     * Safely parses the argument at the given zero-based index as a {@code double}.
     *
     * <p>Called by subclass handlers inspecting floating-point amounts, rates, or scores. Accepts
     * {@link Number} instances or trimmed decimal {@link CharSequence} values.
     *
     * @param ctx the current invocation context (may be {@code null})
     * @param index the zero-based argument index
     * @param defaultValue the fallback value when conversion is not possible
     * @return the converted {@code double} value, or {@code defaultValue} if {@code ctx} is
     *     {@code null}, {@code index} is out of bounds, or the value cannot be converted
     */
    protected double argDouble(InvocationContext ctx, int index, double defaultValue) {
        if (ctx == null) {
            return defaultValue;
        }
        return ctx.argDouble(index, defaultValue);
    }

    /**
     * Safely retrieves the intercepted call's return value cast to the requested type.
     *
     * <p>Called by subclass handlers inside {@link #onExit(InvocationContext)} to inspect or
     * transform the target method's return value. Note: when compiling {@code .java} rule handlers
     * with Janino, add an explicit cast on the call site
     * (for example, {@code (Map) returnValueAs(ctx, Map.class)}).
     *
     * @param <T> the expected return type
     * @param ctx the current invocation context (may be {@code null})
     * @param type the target class to check and cast to (may be {@code null})
     * @return the typed return value, or {@code null} if {@code ctx} is {@code null},
     *     {@code type} is {@code null}, or the return value is {@code null} or not an instance
     *     of {@code type}
     */
    protected <T> T returnValueAs(InvocationContext ctx, Class<T> type) {
        if (ctx == null) {
            return null;
        }
        return ctx.returnValueAs(type);
    }

    /**
     * Enforces the active rule using its configured default message.
     *
     * <p>Called by subclass handlers when a policy condition triggers. Delegates to
     * {@link InvocationContext#enforce()} when {@code ctx} is non-null; otherwise performs a no-op.
     * For {@code AUDIT} or {@code INJECT} rules an audit event is emitted and execution continues;
     * for {@code BLOCK} rules (or when no rule metadata is bound) an audit event is emitted and a
     * {@link RuleBlockedException} is thrown.
     *
     * @param ctx the current invocation context (may be {@code null})
     * @throws RuleBlockedException if the active rule is enforced in blocking mode
     */
    protected void enforce(InvocationContext ctx) {
        if (ctx != null) {
            ctx.enforce();
        }
    }

    /**
     * Enforces the active rule using a custom message.
     *
     * <p>Called by subclass handlers when a policy condition triggers with invocation-specific
     * details. Delegates to {@link InvocationContext#enforce(String)} when {@code ctx} is
     * non-null; otherwise performs a no-op.
     *
     * @param ctx the current invocation context (may be {@code null})
     * @param message the custom violation or audit message (may be {@code null} or blank to fall
     *     back to the active rule's default message)
     * @throws RuleBlockedException if the active rule is enforced in blocking mode
     */
    protected void enforce(InvocationContext ctx, String message) {
        if (ctx != null) {
            ctx.enforce(message);
        }
    }

    /**
     * Emits an audit event for the active rule with the given message.
     *
     * <p>Called by subclass handlers to record informational or diagnostic observations without
     * blocking execution. Delegates to {@link InvocationContext#audit(String)} when {@code ctx} is
     * non-null; otherwise performs a no-op.
     *
     * @param ctx the current invocation context (may be {@code null})
     * @param message the audit message to emit
     */
    protected void audit(InvocationContext ctx, String message) {
        if (ctx != null) {
            ctx.audit(message);
        }
    }
}
