package io.byterules.agent.compiler;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.bootstrap.RuleHandler;

import java.util.Objects;

/**
 * Immutable pairing of a compiled {@link RuleHandler} with its originating {@link BundleMetadata}
 * and {@link RuleDefinition}.
 */
public final class CompiledRule {

    private final BundleMetadata bundleMetadata;
    private final RuleDefinition definition;
    private final RuleHandler handler;

    /**
     * Creates a compiled rule entry.
     *
     * @param bundleMetadata owning bundle metadata
     * @param definition rule definition
     * @param handler compiled rule handler
     */
    public CompiledRule(BundleMetadata bundleMetadata, RuleDefinition definition, RuleHandler handler) {
        this.bundleMetadata = Objects.requireNonNull(bundleMetadata, "bundleMetadata must not be null");
        this.definition = Objects.requireNonNull(definition, "definition must not be null");
        this.handler = Objects.requireNonNull(handler, "handler must not be null");
    }

    /** Returns the owning bundle metadata. */
    public BundleMetadata getBundleMetadata() {
        return bundleMetadata;
    }

    /** Returns the rule definition. */
    public RuleDefinition getDefinition() {
        return definition;
    }

    /** Returns the compiled handler instance. */
    public RuleHandler getHandler() {
        return handler;
    }
}