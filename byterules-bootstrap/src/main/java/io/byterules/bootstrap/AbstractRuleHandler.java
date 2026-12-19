package io.byterules.bootstrap;

/**
 * Optional base class for Java {@link RuleHandler} implementations providing concise,
 * null-safe argument accessors and enforcement/audit helpers.
 */
public abstract class AbstractRuleHandler implements RuleHandler {

    private final RuleMetadata metadata;

    protected AbstractRuleHandler() {
        this(null);
    }

    protected AbstractRuleHandler(RuleMetadata metadata) {
        this.metadata = metadata;
    }

    @Override
    public RuleMetadata metadata() {
        return metadata;
    }

    protected Object argOrNull(InvocationContext ctx, int index) {
        if (ctx == null) {
            return null;
        }
        return ctx.argOrNull(index);
    }

    protected String argString(InvocationContext ctx, int index) {
        if (ctx == null) {
            return "";
        }
        return ctx.argString(index);
    }

    protected String argStringLower(InvocationContext ctx, int index) {
        if (ctx == null) {
            return "";
        }
        return ctx.argStringLower(index);
    }

    protected <T> T argAs(InvocationContext ctx, int index, Class<T> type) {
        if (ctx == null) {
            return null;
        }
        return ctx.argAs(index, type);
    }

    protected long argLong(InvocationContext ctx, int index, long defaultValue) {
        if (ctx == null) {
            return defaultValue;
        }
        return ctx.argLong(index, defaultValue);
    }

    protected double argDouble(InvocationContext ctx, int index, double defaultValue) {
        if (ctx == null) {
            return defaultValue;
        }
        return ctx.argDouble(index, defaultValue);
    }

    protected <T> T returnValueAs(InvocationContext ctx, Class<T> type) {
        if (ctx == null) {
            return null;
        }
        return ctx.returnValueAs(type);
    }

    protected void enforce(InvocationContext ctx) {
        if (ctx != null) {
            ctx.enforce();
        }
    }

    protected void enforce(InvocationContext ctx, String message) {
        if (ctx != null) {
            ctx.enforce(message);
        }
    }

    protected void audit(InvocationContext ctx, String message) {
        if (ctx != null) {
            ctx.audit(message);
        }
    }
}
