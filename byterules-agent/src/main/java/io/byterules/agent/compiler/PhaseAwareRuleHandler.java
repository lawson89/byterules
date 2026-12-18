package io.byterules.agent.compiler;

import io.byterules.agent.config.RuleWhen;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleMetadata;

import java.util.Objects;

public final class PhaseAwareRuleHandler implements RuleHandler {

    private final RuleHandler delegate;
    private final RuleWhen when;
    private final RuleMetadata metadata;

    public PhaseAwareRuleHandler(RuleHandler delegate, RuleWhen when) {
        this(delegate, when, null);
    }

    public PhaseAwareRuleHandler(RuleHandler delegate, RuleWhen when, RuleMetadata metadata) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.when = Objects.requireNonNull(when, "when must not be null");
        this.metadata = metadata;
    }

    public RuleHandler getDelegate() {
        return delegate;
    }

    @Override
    public RuleMetadata metadata() {
        if (metadata != null) {
            return metadata;
        }
        return delegate.metadata();
    }

    @Override
    public void onEnter(InvocationContext ctx) throws Throwable {
        if (!when.isEntry()) {
            return;
        }
        boolean restoreRule = metadata != null && ctx.rule() == null;
        RuleMetadata previousRule = null;
        if (restoreRule) {
            previousRule = ctx.setCurrentRule(metadata);
        }
        try {
            delegate.onEnter(ctx);
        } finally {
            if (restoreRule) {
                ctx.setCurrentRule(previousRule);
            }
        }
    }

    @Override
    public void onExit(InvocationContext ctx) throws Throwable {
        if (!when.isExit()) {
            return;
        }
        boolean restoreRule = metadata != null && ctx.rule() == null;
        RuleMetadata previousRule = null;
        if (restoreRule) {
            previousRule = ctx.setCurrentRule(metadata);
        }
        try {
            delegate.onExit(ctx);
        } finally {
            if (restoreRule) {
                ctx.setCurrentRule(previousRule);
            }
        }
    }
}
