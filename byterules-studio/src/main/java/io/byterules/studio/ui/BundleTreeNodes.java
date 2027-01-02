package io.byterules.studio.ui;

import io.byterules.agent.config.RuleDefinition;
import io.byterules.studio.bundles.BundleEntry;

/**
 * Tree user-object node types displayed inside {@link BundleExplorerPanel}.
 */
final class BundleTreeNodes {

    private BundleTreeNodes() {
    }

    static final class BundleTreeNode {
        final BundleEntry entry;

        BundleTreeNode(BundleEntry entry) {
            this.entry = entry;
        }

        @Override
        public String toString() {
            return entry.getDisplayTitle();
        }
    }

    static final class RuleTreeNode {
        final BundleEntry parentEntry;
        final RuleDefinition rule;

        RuleTreeNode(BundleEntry parentEntry, RuleDefinition rule) {
            this.parentEntry = parentEntry;
            this.rule = rule;
        }

        @Override
        public String toString() {
            return rule.getId();
        }
    }
}
