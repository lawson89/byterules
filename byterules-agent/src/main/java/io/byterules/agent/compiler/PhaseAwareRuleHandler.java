package io.byterules.agent.compiler;

import io.byterules.agent.config.RuleWhen;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;

import java.util.Objects;

public final class PhaseAwareRuleHandler implements RuleHandler {

    private final RuleHandler delegate;
    private final RuleWhen when;

    public PhaseAwareRuleHandler(RuleHandler delegate, RuleWhen when) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.when = Objects.requireNonNull(when, "when must not be null");
    }

    public RuleHandler getDelegate() {
        return delegate;
    }

    public RuleWhen getWhen() {
        return when;
    }

    @Override
    public void onEnter(InvocationContext ctx) throws Throwable {
        if (when.isEntry()) {
            delegate.onEnter(ctx);
        }
    }

    @Override
    public void onExit(InvocationContext ctx) throws Throwable {
        if (when.isExit()) {
            delegate.onExit(ctx);
        }
    }
}
