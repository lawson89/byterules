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

/**
 * Immutable snapshot of all enabled bundles, their compiled rules, lookup indices, and the
 * active {@link RuleRegistry} produced by {@link RuleSetCompiler}.
 */
public final class CompiledRuleSet {

    private final List<BundleMetadata> bundles;
    private final List<CompiledRule> compiledRules;
    private final Map<String, CompiledRule> rulesById;
    private final Map<String, Integer> ruleCountsByBundleId;
    private final RuleRegistry registry;

    /**
     * Creates a compiled rule set with precomputed ID and per-bundle rule count indices.
     *
     * @param bundles enabled bundle metadata list
     * @param compiledRules compiled rules across those bundles
     * @param registry rule registry used for runtime dispatch
     */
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
        Map<String, Integer> countsByBundle = new LinkedHashMap<>();
        for (CompiledRule rule : this.compiledRules) {
            byId.put(rule.getDefinition().getQualifiedId(), rule);
            String bundleId = rule.getBundleMetadata().getId();
            Integer existing = countsByBundle.get(bundleId);
            if (existing == null) {
                countsByBundle.put(bundleId, 1);
            } else {
                countsByBundle.put(bundleId, existing + 1);
            }
        }
        this.rulesById = Collections.unmodifiableMap(byId);
        this.ruleCountsByBundleId = Collections.unmodifiableMap(countsByBundle);
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
    }

    /** Returns the unmodifiable list of enabled bundle metadata entries. */
    public List<BundleMetadata> getBundles() {
        return bundles;
    }

    /** Returns the number of enabled bundles in this rule set. */
    public int getBundleCount() {
        return bundles.size();
    }

    /** Returns the unmodifiable list of all compiled rules. */
    public List<CompiledRule> getCompiledRules() {
        return compiledRules;
    }

    /**
     * Returns the number of compiled rules belonging to {@code bundleId}.
     *
     * @param bundleId the bundle identifier (may be {@code null})
     * @return the compiled rule count, or {@code 0} if absent
     */
    public int getCompiledRuleCount(String bundleId) {
        if (bundleId == null) {
            return 0;
        }
        Integer count = ruleCountsByBundleId.get(bundleId);
        if (count == null) {
            return 0;
        }
        return count;
    }

    /**
     * Looks up a compiled rule by its qualified ID ({@code bundleId:ruleId}).
     *
     * @param qualifiedRuleId the qualified rule identifier (may be {@code null})
     * @return the matching {@link CompiledRule}, or empty if not found
     */
    public Optional<CompiledRule> findById(String qualifiedRuleId) {
        if (qualifiedRuleId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(rulesById.get(qualifiedRuleId));
    }

    /** Returns the {@link RuleRegistry} backing runtime handler resolution. */
    public RuleRegistry getRegistry() {
        return registry;
    }

    /** Returns the total number of compiled rules in this rule set. */
    public int size() {
        return compiledRules.size();
    }

    /** Returns {@code true} if this rule set contains no compiled rules. */
    public boolean isEmpty() {
        return compiledRules.isEmpty();
    }
}
