package io.byterules.agent.compiler;

import io.byterules.agent.config.RuleWhen;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleMetadata;

import java.util.Objects;

final class PhaseAwareRuleHandler implements RuleHandler {

    private final RuleHandler delegate;
    private final RuleWhen when;
    private final RuleMetadata metadata;

    PhaseAwareRuleHandler(RuleHandler delegate, RuleWhen when, RuleMetadata metadata) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.when = Objects.requireNonNull(when, "when must not be null");
        this.metadata = Objects.requireNonNull(metadata, "metadata must not be null");
    }

    RuleHandler getDelegate() {
        return delegate;
    }

    @Override
    public RuleMetadata metadata() {
        return metadata;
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