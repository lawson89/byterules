package io.byterules.agent.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class BundleSet {

    private final List<RuleBundle> bundles;

    public BundleSet(List<RuleBundle> bundles) {
        if (bundles == null || bundles.isEmpty()) {
            this.bundles = Collections.emptyList();
        } else {
            this.bundles = Collections.unmodifiableList(new ArrayList<>(bundles));
        }
    }

    public List<RuleBundle> getBundles() {
        return bundles;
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

    public int size() {
        return bundles.size();
    }

    public boolean isEmpty() {
        return bundles.isEmpty();
    }
}