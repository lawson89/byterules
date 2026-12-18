package io.byterules.agent.compiler;

import io.byterules.bootstrap.InvocationContext;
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

    public InvocationJexlContext(InvocationContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx must not be null");
    }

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
            case "rule":
                return ctx.rule();
            default:
                return null;
        }
    }

    @Override
    public void set(String name, Object value) {
        if (locals == null) {
            locals = new HashMap<>();
        }
        locals.put(name, value);
    }

    @Override
    public boolean has(String name) {
        if (name == null) {
            return false;
        }
        if (locals != null && locals.containsKey(name)) {
            return true;
        }
        switch (name) {
            case "ctx":
            case "self":
            case "args":
            case "signature":
            case "returnValue":
            case "thrown":
            case "user":
            case "ruleContext":
            case "rule":
                return true;
            default:
                return false;
        }
    }
}
