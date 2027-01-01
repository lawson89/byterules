package io.byterules.studio.ui;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.studio.bundles.BundleEntry;
import io.byterules.studio.bundles.BundleTreeModelHelper;

import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import java.awt.Component;
import java.util.function.BooleanSupplier;

/**
 * Tree cell renderer for bundle and rule nodes inside {@link BundleExplorerPanel}.
 */
final class BundleTreeCellRenderer extends DefaultTreeCellRenderer {

    private final BundleIconLoader iconLoader;
    private final BooleanSupplier darkThemeSupplier;

    BundleTreeCellRenderer(BundleIconLoader iconLoader, BooleanSupplier darkThemeSupplier) {
        this.iconLoader = iconLoader;
        this.darkThemeSupplier = darkThemeSupplier;
    }

    @Override
    public Component getTreeCellRendererComponent(
            JTree tree,
            Object value,
            boolean sel,
            boolean expanded,
            boolean leaf,
            int row,
            boolean hasFocus) {
        super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
        if (!(value instanceof DefaultMutableTreeNode)) {
            return this;
        }
        Object userObject = ((DefaultMutableTreeNode) value).getUserObject();
        String muted = DialogFormHelper.toHexColor(DialogFormHelper.resolveMutedForeground(), "#787878");
        if (userObject instanceof BundleTreeNodes.BundleTreeNode) {
            BundleEntry entry = ((BundleTreeNodes.BundleTreeNode) userObject).entry;
            setIcon(iconLoader.loadBundleIcon(entry, BundleIconLoader.TREE_ICON_SIZE, darkThemeSupplier.getAsBoolean()));
            RuleBundle bundle = entry.getBundle();
            if (bundle == null || bundle.getMetadata() == null) {
                if (sel) {
                    setText("<html><b>[ERROR]</b> " + DialogFormHelper.escapeHtml(entry.getDisplayName()) + "</html>");
                } else {
                    setText("<html><span style='color:#DC4B4B;'><b>[ERROR]</b></span> "
                            + DialogFormHelper.escapeHtml(entry.getDisplayName()) + "</html>");
                }
                return this;
            }
            BundleMetadata m = bundle.getMetadata();
            String displayName = m.getId();
            if (m.getName() != null && !m.getName().trim().isEmpty()) {
                displayName = m.getName();
            }
            String summary = BundleTreeModelHelper.formatRuleCountSummary(bundle);
            String statusHtml;
            if (!entry.isValid()) {
                statusHtml = "<span style='color:#DC4B4B;'><b>ERROR</b></span>";
            } else if (!m.isEnabled()) {
                statusHtml = "<span style='color:" + muted + ";'>disabled</span>";
            } else {
                statusHtml = "<span style='color:#2E9B56;'>OK</span>";
            }
            if (sel) {
                setText("<html><b>" + DialogFormHelper.escapeHtml(displayName) + "</b> "
                        + DialogFormHelper.escapeHtml(m.getId() + " v" + m.getVersion())
                        + " &middot; " + DialogFormHelper.escapeHtml(summary) + "</html>");
            } else {
                setText("<html><b>" + DialogFormHelper.escapeHtml(displayName) + "</b> "
                        + "<span style='color:" + muted + ";'>"
                        + DialogFormHelper.escapeHtml(m.getId() + " v" + m.getVersion())
                        + " &middot; " + DialogFormHelper.escapeHtml(summary)
                        + "</span> &middot; " + statusHtml + "</html>");
            }
        } else if (userObject instanceof BundleTreeNodes.RuleTreeNode) {
            setIcon(null);
            BundleTreeNodes.RuleTreeNode ruleNode = (BundleTreeNodes.RuleTreeNode) userObject;
            RuleDefinition rule = ruleNode.rule;
            String actionName = "AUDIT";
            String actionColor = DialogFormHelper.toHexColor(StudioThemeColors.ACTION_AUDIT_COLOR, "#3791E1");
            if (rule.getAction() == RuleAction.BLOCK) {
                actionName = "BLOCK";
                actionColor = DialogFormHelper.toHexColor(StudioThemeColors.ACTION_BLOCK_COLOR, "#DC4B4B");
            } else if (rule.getAction() == RuleAction.INJECT) {
                actionName = "INJECT";
                actionColor = DialogFormHelper.toHexColor(StudioThemeColors.ACTION_INJECT_COLOR, "#AA69E1");
            }
            String disabledSuffix = "";
            if (!rule.isEnabled()) {
                disabledSuffix = " <span style='color:" + muted + ";'>[disabled]</span>";
            }
            if (sel) {
                setText("<html>[" + actionName + "] "
                        + DialogFormHelper.escapeHtml(rule.getId())
                        + " (" + DialogFormHelper.escapeHtml(String.valueOf(rule.getWhen())) + ")</html>");
            } else {
                setText("<html><span style='color:" + actionColor + ";'><b>[" + actionName + "]</b></span> "
                        + DialogFormHelper.escapeHtml(rule.getId())
                        + " <span style='color:" + muted + ";'>("
                        + DialogFormHelper.escapeHtml(String.valueOf(rule.getWhen()))
                        + ", " + DialogFormHelper.escapeHtml(String.valueOf(rule.getHandlerSource().getType()))
                        + ")</span>" + disabledSuffix + "</html>");
            }
        }
        return this;
    }
}
