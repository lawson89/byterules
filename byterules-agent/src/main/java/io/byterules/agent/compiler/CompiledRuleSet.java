package io.byterules.agent.compiler;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.bootstrap.RuleRegistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class CompiledRuleSet {

    private final List<BundleMetadata> bundles;
    private final List<CompiledRule> compiledRules;
    private final Map<String, CompiledRule> rulesById;
    private final RuleRegistry registry;

    public CompiledRuleSet(
            List<BundleMetadata> bundles,
            List<CompiledRule> compiledRules,
            RuleRegistry registry) {
        if (bundles == null || bundles.isEmpty()) {
            this.bundles = Collections.emptyList();
        } else {
            this.bundles = Collections.unmodifiableList(new ArrayList<>(bundles));
        }
        if (compiledRules == null || compiledRules.isEmpty()) {
            this.compiledRules = Collections.emptyList();
        } else {
            this.compiledRules = Collections.unmodifiableList(new ArrayList<>(compiledRules));
        }
        Map<String, CompiledRule> byId = new LinkedHashMap<>();
        for (CompiledRule rule : this.compiledRules) {
            byId.put(rule.getDefinition().getQualifiedId(), rule);
        }
        this.rulesById = Collections.unmodifiableMap(byId);
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
    }

    public List<BundleMetadata> getBundles() {
        return bundles;
    }

    public int getBundleCount() {
        return bundles.size();
    }

    public List<CompiledRule> getCompiledRules() {
        return compiledRules;
    }

    public Optional<CompiledRule> findById(String qualifiedRuleId) {
        if (qualifiedRuleId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(rulesById.get(qualifiedRuleId));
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