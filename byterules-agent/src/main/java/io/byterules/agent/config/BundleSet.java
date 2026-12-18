package io.byterules.agent.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class BundleSet {

    private final List<RuleBundle> bundles;
    private final boolean testModeEnabled;

    public BundleSet(List<RuleBundle> bundles, boolean testModeEnabled) {
        if (bundles == null || bundles.isEmpty()) {
            this.bundles = Collections.emptyList();
        } else {
            this.bundles = Collections.unmodifiableList(new ArrayList<>(bundles));
        }
        this.testModeEnabled = testModeEnabled;
    }

    public List<RuleBundle> getBundles() {
        return bundles;
    }

    public List<RuleBundle> getEnabledBundles() {
        List<RuleBundle> enabled = new ArrayList<>();
        for (RuleBundle bundle : bundles) {
            if (bundle.getMetadata().isEnabled()) {
                enabled.add(bundle);
            }
        }
        return Collections.unmodifiableList(enabled);
    }

    public List<RuleDefinition> getRules() {
        List<RuleDefinition> allRules = new ArrayList<>();
        for (RuleBundle bundle : bundles) {
            if (bundle.getMetadata().isEnabled()) {
                allRules.addAll(bundle.getRules());
            }
        }
        return Collections.unmodifiableList(allRules);
    }

    public boolean isTestModeEnabled() {
        return testModeEnabled;
    }

    public int size() {
        return bundles.size();
    }

    public boolean isEmpty() {
        return bundles.isEmpty();
    }
}