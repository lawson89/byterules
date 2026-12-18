package io.byterules.agent.compiler;

import io.byterules.agent.config.RuleDefinition;
import io.byterules.bootstrap.RuleHandler;

import java.util.Objects;

public final class CompiledRule {

    private final RuleDefinition definition;
    private final RuleHandler handler;

    public CompiledRule(RuleDefinition definition, RuleHandler handler) {
        this.definition = Objects.requireNonNull(definition, "definition must not be null");
        this.handler = Objects.requireNonNull(handler, "handler must not be null");
    }

    public RuleDefinition getDefinition() {
        return definition;
    }

    public RuleHandler getHandler() {
        return handler;
    }
}
