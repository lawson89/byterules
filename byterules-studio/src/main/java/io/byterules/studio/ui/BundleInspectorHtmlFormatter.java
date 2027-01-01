package io.byterules.studio.ui;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.studio.bundles.BundleEntry;
import io.byterules.studio.bundles.BundleTreeModelHelper;

import javax.swing.UIManager;
import java.util.List;

/**
 * Formats HTML summaries for the {@link BundleExplorerPanel} details pane.
 */
final class BundleInspectorHtmlFormatter {

    private BundleInspectorHtmlFormatter() {
    }

    static String formatEmptySelectionHtml(boolean darkTheme) {
        return wrapHtmlBody(
                "<p style='color:" + mutedHex()
                        + ";margin:8px;'>Select a bundle or rule in the tree to inspect its metadata and source.</p>",
                darkTheme);
    }

    static String formatRootSummaryHtml(int rootCount, boolean darkTheme) {
        return wrapHtmlBody(
                "<p style='margin:8px;'>Configured Bundle Roots: <b>" + rootCount + "</b></p>",
                darkTheme);
    }

    static String formatBundleHtml(BundleEntry entry, boolean darkTheme) {
        StringBuilder body = new StringBuilder();
        RuleBundle bundle = entry.getBundle();
        BundleMetadata m = null;
        if (bundle != null) {
            m = bundle.getMetadata();
        }
        String title = entry.getDisplayName();
        if (m != null && m.getName() != null && !m.getName().trim().isEmpty()) {
            title = m.getName();
        }
        body.append("<div style='font-size:13pt;font-weight:bold;margin-bottom:4px;'>")
                .append(DialogFormHelper.escapeHtml(title))
                .append("</div>");

        body.append("<div style='margin-bottom:8px;'>");
        if (entry.isValid()) {
            body.append(pillHtml("VALID", "#2E9B56", "#FFFFFF"));
        } else {
            body.append(pillHtml("ERROR", "#DC4B4B", "#FFFFFF"));
        }
        if (m != null) {
            body.append(" ");
            if (m.isEnabled()) {
                body.append(pillHtml("ENABLED", "#3791E1", "#FFFFFF"));
            } else {
                body.append(pillHtml("DISABLED", "#7A7A7A", "#FFFFFF"));
            }
            if (m.getDefaultMode() != null) {
                body.append(" ").append(pillHtml(m.getDefaultMode().name(), "#607D8B", "#FFFFFF"));
            }
            if (m.getEffectiveDefaultAction() != null) {
                body.append(" ").append(actionPillHtml(m.getEffectiveDefaultAction()));
            }
        }
        body.append("</div>");

        if (!entry.isValid() && entry.getErrorMessage() != null && !entry.getErrorMessage().trim().isEmpty()) {
            body.append("<div style='color:#DC4B4B;margin-bottom:8px;'><b>Error:</b> ")
                    .append(DialogFormHelper.escapeHtml(entry.getErrorMessage()))
                    .append("</div>");
        }

        if (m != null && m.getDescription() != null && !m.getDescription().trim().isEmpty()) {
            body.append("<div style='margin-bottom:8px;'>")
                    .append(DialogFormHelper.escapeHtml(m.getDescription()))
                    .append("</div>");
        }

        body.append("<table cellpadding='2' cellspacing='0' style='width:100%;'>");
        if (m != null) {
            appendKvRow(body, "ID", m.getId());
            appendKvRow(body, "Version", m.getVersion());
            appendKvRow(body, "Category", m.getCategory());
            if (m.getTags() != null && !m.getTags().isEmpty()) {
                appendKvRow(body, "Tags", joinStrings(m.getTags()));
            }
            appendKvRow(body, "Author", m.getAuthor());
            appendKvRow(body, "License", m.getLicense());
            if (m.getIcon() != null && !m.getIcon().trim().isEmpty()) {
                appendKvRow(body, "Icon", m.getIcon());
            }
            if (m.getJexlAllow() != null && !m.getJexlAllow().isEmpty()) {
                appendKvRow(body, "JEXL Allow", joinStrings(m.getJexlAllow()));
            }
        }
        if (bundle != null) {
            appendKvRow(body, "Rules", BundleTreeModelHelper.formatRuleCountSummary(bundle));
        }
        if (entry.getManifestPath() != null) {
            appendKvRow(body, "Manifest", entry.getManifestPath().toString());
        } else if (entry.getSourcePath() != null) {
            appendKvRow(body, "Path", entry.getSourcePath().toString());
        }
        body.append("</table>");

        if (bundle != null && !bundle.getSkippedRules().isEmpty()) {
            body.append("<div style='margin-top:10px;padding:6px 8px;border:1px solid #C88A2E;'>");
            body.append("<b>Skipped TEST Rules (").append(bundle.getSkippedRules().size()).append(")</b><br>");
            body.append("<span style='color:").append(mutedHex()).append(";'>");
            body.append("Enable <b>Test Mode</b> above to compile and test these rules:</span><ul style='margin:4px 0 2px 16px;'>");
            for (RuleDefinition skipped : bundle.getSkippedRules()) {
                body.append("<li><code>").append(DialogFormHelper.escapeHtml(skipped.getId())).append("</code>");
                if (skipped.getAction() != null) {
                    body.append(" (").append(DialogFormHelper.escapeHtml(skipped.getAction().name())).append(")");
                }
                body.append("</li>");
            }
            body.append("</ul></div>");
        }
        return wrapHtmlBody(body.toString(), darkTheme);
    }

    static String formatRuleHtml(RuleDefinition rule, boolean darkTheme) {
        StringBuilder body = new StringBuilder();
        body.append("<div style='font-size:13pt;font-weight:bold;margin-bottom:4px;'>")
                .append(DialogFormHelper.escapeHtml(rule.getId()))
                .append("</div>");

        body.append("<div style='margin-bottom:8px;'>");
        if (rule.getAction() != null) {
            body.append(actionPillHtml(rule.getAction())).append(" ");
        }
        if (rule.getWhen() != null) {
            body.append(pillHtml(rule.getWhen().name(), "#607D8B", "#FFFFFF")).append(" ");
        }
        if (rule.getMode() != null) {
            body.append(pillHtml(rule.getMode().name(), "#546E7A", "#FFFFFF")).append(" ");
        }
        if (rule.isEnabled()) {
            body.append(pillHtml("ENABLED", "#2E9B56", "#FFFFFF"));
        } else {
            body.append(pillHtml("DISABLED", "#7A7A7A", "#FFFFFF"));
        }
        body.append("</div>");

        if (rule.getEffectiveMessage() != null && !rule.getEffectiveMessage().trim().isEmpty()) {
            body.append("<div style='margin-bottom:8px;'>")
                    .append(DialogFormHelper.escapeHtml(rule.getEffectiveMessage()))
                    .append("</div>");
        }

        body.append("<table cellpadding='2' cellspacing='0' style='width:100%;'>");
        appendKvRow(body, "Qualified ID", rule.getQualifiedId());
        TargetMatcherSpec t = rule.getTarget();
        if (t != null) {
            if (t.hasClasses()) {
                appendKvRow(body, "Classes", joinStrings(t.getClasses()));
            }
            if (t.hasSupertype()) {
                appendKvRow(body, "Supertype", t.getSupertype());
            }
            if (t.getMethods() != null && !t.getMethods().isEmpty()) {
                appendKvRow(body, "Methods", joinStrings(t.getMethods()));
            }
            if (t.hasParams()) {
                appendKvRow(body, "Params", joinStrings(t.getParams()));
            }
        }
        HandlerSource hs = rule.getHandlerSource();
        if (hs != null) {
            appendKvRow(body, "Handler Type", String.valueOf(hs.getType()));
            if (hs.getRawValue() != null && !hs.getRawValue().trim().isEmpty()) {
                appendKvRow(body, "Handler", hs.getRawValue());
            }
            if (hs.getResolvedPath() != null) {
                appendKvRow(body, "File", hs.getResolvedPath().toString());
            }
        }
        body.append("</table>");
        return wrapHtmlBody(body.toString(), darkTheme);
    }

    static String wrapHtmlBody(String innerHtml, boolean darkTheme) {
        String fg = DialogFormHelper.toHexColor(UIManager.getColor("Label.foreground"), "#222222");
        String bg = DialogFormHelper.toHexColor(UIManager.getColor("TextArea.background"), "#FFFFFF");
        if (darkTheme) {
            fg = DialogFormHelper.toHexColor(UIManager.getColor("Label.foreground"), "#E6E6E6");
            bg = DialogFormHelper.toHexColor(UIManager.getColor("TextArea.background"), "#2B2D30");
        }
        return "<html><body style='font-family:sans-serif;font-size:11pt;color:" + fg
                + ";background-color:" + bg + ";padding:6px 8px;'>"
                + innerHtml + "</body></html>";
    }

    private static void appendKvRow(StringBuilder sb, String label, String value) {
        if (value == null || value.trim().isEmpty()) {
            return;
        }
        sb.append("<tr><td style='color:").append(mutedHex())
                .append(";white-space:nowrap;padding-right:10px;vertical-align:top;'><b>")
                .append(DialogFormHelper.escapeHtml(label))
                .append("</b></td><td style='vertical-align:top;'>")
                .append(DialogFormHelper.escapeHtml(value))
                .append("</td></tr>");
    }

    private static String mutedHex() {
        return DialogFormHelper.toHexColor(DialogFormHelper.resolveMutedForeground(), "#787878");
    }

    private static String pillHtml(String text, String bgHex, String fgHex) {
        return "<span style='background-color:" + bgHex + ";color:" + fgHex
                + ";font-size:9pt;font-weight:bold;padding:1px 5px;'>&nbsp;"
                + DialogFormHelper.escapeHtml(text) + "&nbsp;</span>";
    }

    private static String actionPillHtml(RuleAction action) {
        if (action == RuleAction.BLOCK) {
            return pillHtml("BLOCK", DialogFormHelper.toHexColor(StudioThemeColors.ACTION_BLOCK_COLOR, "#DC4B4B"), "#FFFFFF");
        }
        if (action == RuleAction.INJECT) {
            return pillHtml("INJECT", DialogFormHelper.toHexColor(StudioThemeColors.ACTION_INJECT_COLOR, "#AA69E1"), "#FFFFFF");
        }
        return pillHtml("AUDIT", DialogFormHelper.toHexColor(StudioThemeColors.ACTION_AUDIT_COLOR, "#3791E1"), "#FFFFFF");
    }

    private static String joinStrings(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(items.get(i));
        }
        return sb.toString();
    }
}
