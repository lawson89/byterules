package io.byterules.agent.compiler;

import io.byterules.agent.config.RuleDefinition;
import io.byterules.bootstrap.RuleHandler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class CompiledRule {

    private final RuleDefinition definition;
    private final RuleHandler handler;
    private final List<String> targetKeys;

    public CompiledRule(RuleDefinition definition, RuleHandler handler, List<String> targetKeys) {
        this.definition = Objects.requireNonNull(definition, "definition must not be null");
        this.handler = Objects.requireNonNull(handler, "handler must not be null");
        if (targetKeys == null) {
            this.targetKeys = Collections.emptyList();
        } else {
            this.targetKeys = Collections.unmodifiableList(new ArrayList<>(targetKeys));
        }
    }

    public RuleDefinition getDefinition() {
        return definition;
    }

    public RuleHandler getHandler() {
        return handler;
    }

    public List<String> getTargetKeys() {
        return targetKeys;
    }
}
