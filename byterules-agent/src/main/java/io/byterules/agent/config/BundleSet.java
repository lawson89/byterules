package io.byterules.agent.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable collection of loaded {@link RuleBundle} instances.
 */
public final class BundleSet {

    private final List<RuleBundle> bundles;

    /**
     * Creates a bundle set holding an unmodifiable defensive copy of {@code bundles}.
     *
     * @param bundles the loaded bundles (may be {@code null} or empty)
     */
    public BundleSet(List<RuleBundle> bundles) {
        if (bundles == null || bundles.isEmpty()) {
            this.bundles = Collections.emptyList();
        } else {
            this.bundles = Collections.unmodifiableList(new ArrayList<>(bundles));
        }
    }

    /** Returns the unmodifiable list of bundles. */
    public List<RuleBundle> getBundles() {
        return bundles;
    }

    /** Returns the number of bundles in this set. */
    public int size() {
        return bundles.size();
    }

    /** Returns {@code true} if this set contains no bundles. */
    public boolean isEmpty() {
        return bundles.isEmpty();
    }
}