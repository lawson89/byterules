package io.byterules.agent.compiler;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.bootstrap.RuleHandler;

import java.util.Objects;

public final class CompiledRule {

    private final BundleMetadata bundleMetadata;
    private final RuleDefinition definition;
    private final RuleHandler handler;

    public CompiledRule(BundleMetadata bundleMetadata, RuleDefinition definition, RuleHandler handler) {
        this.bundleMetadata = Objects.requireNonNull(bundleMetadata, "bundleMetadata must not be null");
        this.definition = Objects.requireNonNull(definition, "definition must not be null");
        this.handler = Objects.requireNonNull(handler, "handler must not be null");
    }

    public BundleMetadata getBundleMetadata() {
        return bundleMetadata;
    }

    public RuleDefinition getDefinition() {
        return definition;
    }

    public RuleHandler getHandler() {
        return handler;
    }
}