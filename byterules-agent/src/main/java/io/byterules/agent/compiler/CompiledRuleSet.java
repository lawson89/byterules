package io.byterules.agent.compiler;

import io.byterules.bootstrap.RuleRegistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class CompiledRuleSet {

    private final List<CompiledRule> compiledRules;
    private final Map<String, CompiledRule> rulesById;
    private final RuleRegistry registry;

    public CompiledRuleSet(List<CompiledRule> compiledRules, RuleRegistry registry) {
        if (compiledRules == null) {
            this.compiledRules = Collections.emptyList();
        } else {
            this.compiledRules = Collections.unmodifiableList(new ArrayList<>(compiledRules));
        }
        Map<String, CompiledRule> byId = new LinkedHashMap<>();
        for (CompiledRule rule : this.compiledRules) {
            byId.put(rule.getDefinition().getId(), rule);
        }
        this.rulesById = Collections.unmodifiableMap(byId);
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
    }

    public List<CompiledRule> getCompiledRules() {
        return compiledRules;
    }

    public Optional<CompiledRule> findById(String ruleId) {
        if (ruleId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(rulesById.get(ruleId));
    }

    public RuleRegistry getRegistry() {
        return registry;
    }

    public int size() {
        return compiledRules.size();
    }

    public boolean isEmpty() {
        return compiledRules.isEmpty();
    }
}
