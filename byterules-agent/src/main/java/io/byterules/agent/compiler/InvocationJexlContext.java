package io.byterules.agent.compiler;

import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.helpers.HttpHelpers;
import io.byterules.bootstrap.helpers.JdbcHelpers;
import io.byterules.bootstrap.helpers.NetHelpers;
import io.byterules.bootstrap.helpers.PiiHelpers;
import io.byterules.bootstrap.helpers.ProcessHelpers;
import io.byterules.bootstrap.helpers.TextHelpers;
import org.apache.commons.jexl3.JexlContext;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Allocation-free {@link JexlContext} backed directly by an {@link InvocationContext}.
 * Allocates a backing {@link HashMap} lazily only if a script sets local variables via {@link #set(String, Object)}.
 */
public final class InvocationJexlContext implements JexlContext {

    private final InvocationContext ctx;
    private Map<String, Object> locals;

    /**
     * Creates a JEXL context wrapping {@code ctx}.
     *
     * @param ctx the invocation context backing built-in variables
     */
    public InvocationJexlContext(InvocationContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx must not be null");
    }

    /**
     * Resolves a local variable or one of the built-in variables: {@code ctx}, {@code self},
     * {@code args}, {@code arg0}..{@code arg3}, {@code argCount}, {@code signature},
     * {@code returnValue}, {@code thrown}, {@code user}, {@code ruleContext},
     * {@code globalContext}, {@code rule}, {@code text}, {@code sql}, {@code http}, {@code net},
     * {@code proc}, and {@code pii}.
     *
     * @param name variable name
     * @return the resolved value, or {@code null} if unknown
     */
    @Override
    public Object get(String name) {
        if (name == null) {
            return null;
        }
        if (locals != null && locals.containsKey(name)) {
            return locals.get(name);
        }
        switch (name) {
            case "ctx":
                return ctx;
            case "self":
                return ctx.self();
            case "args":
                return ctx.args();
            case "arg0":
                return ctx.argOrNull(0);
            case "arg1":
                return ctx.argOrNull(1);
            case "arg2":
                return ctx.argOrNull(2);
            case "arg3":
                return ctx.argOrNull(3);
            case "argCount":
                return ctx.argCount();
            case "signature":
                return ctx.signature();
            case "returnValue":
                return ctx.returnValue();
            case "thrown":
                return ctx.thrown();
            case "user":
                return ctx.currentUser();
            case "ruleContext":
                return ctx.ruleContext();
            case "globalContext":
                return RuleContext.global();
            case "rule":
                return ctx.rule();
            case "text":
                return TextHelpers.INSTANCE;
            case "sql":
                return JdbcHelpers.INSTANCE;
            case "http":
                return HttpHelpers.INSTANCE;
            case "net":
                return NetHelpers.INSTANCE;
            case "proc":
                return ProcessHelpers.INSTANCE;
            case "pii":
                return PiiHelpers.INSTANCE;
            default:
                return null;
        }
    }

    /** {@inheritDoc} */
    @Override
    public void set(String name, Object value) {
        if (locals == null) {
            locals = new HashMap<>();
        }
        locals.put(name, value);
    }

    /** {@inheritDoc} */
    @Override
    public boolean has(String name) {
        if (name == null) {
            return false;
        }
        if (locals != null && locals.containsKey(name)) {
            return true;
        }
        return isBuiltInVariable(name);
    }

    static boolean isBuiltInVariable(String name) {
        if (name == null) {
            return false;
        }
        switch (name) {
            case "ctx":
            case "self":
            case "args":
            case "arg0":
            case "arg1":
            case "arg2":
            case "arg3":
            case "argCount":
            case "signature":
            case "returnValue":
            case "thrown":
            case "user":
            case "ruleContext":
            case "globalContext":
            case "rule":
            case "text":
            case "sql":
            case "http":
            case "net":
            case "proc":
            case "pii":
                return true;
            default:
                return false;
        }
    }
}
