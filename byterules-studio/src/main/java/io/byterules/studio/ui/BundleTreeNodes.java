package io.byterules.studio.ui;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.RuleBundle;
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
            RuleBundle bundle = entry.getBundle();
            if (bundle == null || bundle.getMetadata() == null) {
                return entry.getDisplayName();
            }
            BundleMetadata m = bundle.getMetadata();
            if (m.getName() != null && !m.getName().trim().isEmpty()) {
                return m.getName();
            }
            return m.getId();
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
