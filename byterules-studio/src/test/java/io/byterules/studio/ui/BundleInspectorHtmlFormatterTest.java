package io.byterules.studio.ui;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.studio.bundles.BundleEntry;
import org.junit.jupiter.api.Test;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import java.awt.Component;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BundleInspectorHtmlFormatterTest {

    @Test
    void formatsValidAndInvalidBundleHtmlIncludingSkippedTestRules() {
        BundleMetadata meta = new BundleMetadata(
                "sec-core",
                "Security <Core>",
                "1.2.0",
                "Blocks & audits risky calls",
                "security",
                Arrays.asList("jdbc", "exec"),
                "Alice",
                "2026-12-31",
                "Apache-2.0",
                null,
                null,
                null,
                null,
                true,
                RuleMode.SECURITY,
                RuleAction.BLOCK,
                Collections.singletonList("io.byterules.bootstrap.helpers.TextHelpers"));

        RuleDefinition activeRule = new RuleDefinition(
                "sec-core",
                "block-exec",
                true,
                new TargetMatcherSpec(Collections.singletonList("java.lang.Runtime"), null, "exec", Collections.singletonList("java.lang.String")),
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.BLOCK,
                "Blocked <exec>",
                HandlerSource.jexlExpr("true"));

        RuleDefinition skippedTestRule = new RuleDefinition(
                "sec-core",
                "fault-inject",
                true,
                new TargetMatcherSpec(null, "com.example.Gateway", "charge", Collections.emptyList()),
                RuleWhen.EXIT,
                RuleMode.TEST,
                RuleAction.INJECT,
                "Injected fault",
                HandlerSource.jexlExpr("false"));

        RuleBundle bundle = new RuleBundle(
                Paths.get("bundles/sec-core"),
                Paths.get("bundles/sec-core/bundle.toml"),
                meta,
                Collections.singletonList(activeRule),
                Collections.singletonList(skippedTestRule));

        BundleEntry validEntry = new BundleEntry(
                bundle.getBaseDirectory(), bundle.getManifestFile(), bundle, true, 1, null, "");
        String validHtml = BundleInspectorHtmlFormatter.formatBundleHtml(validEntry, false);
        assertTrue(validHtml.contains("Security &lt;Core&gt;"));
        assertTrue(validHtml.contains("VALID"));
        assertTrue(validHtml.contains("Skipped TEST Rules (1)"));
        assertTrue(validHtml.contains("fault-inject"));
        assertTrue(validHtml.contains("Blocks &amp; audits risky calls"));

        BundleEntry errorEntry = BundleEntry.error(Paths.get("bundles/broken"), "Bad TOML <line 3>");
        String errorHtml = BundleInspectorHtmlFormatter.formatBundleHtml(errorEntry, true);
        assertTrue(errorHtml.contains("ERROR"));
        assertTrue(errorHtml.contains("Bad TOML &lt;line 3&gt;"));
        assertFalse(errorHtml.contains("Skipped TEST Rules"));
    }

    @Test
    void formatsRuleHtmlAndEscapesValues() {
        RuleDefinition classRule = new RuleDefinition(
                "sec-core",
                "sql-audit",
                true,
                new TargetMatcherSpec(Collections.singletonList("java.sql.Statement"), null, "executeQuery", Collections.singletonList("java.lang.String")),
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                "SQL <audit>",
                HandlerSource.jexlExpr("ctx.argCount() > 0"));

        String classHtml = BundleInspectorHtmlFormatter.formatRuleHtml(classRule, false);
        assertTrue(classHtml.contains("sql-audit"));
        assertTrue(classHtml.contains("AUDIT"));
        assertTrue(classHtml.contains("java.sql.Statement"));
        assertTrue(classHtml.contains("executeQuery"));
        assertTrue(classHtml.contains("java.lang.String"));
        assertTrue(classHtml.contains("SQL &lt;audit&gt;"));

        RuleDefinition supertypeRule = new RuleDefinition(
                "sec-core",
                "gateway-inject",
                false,
                new TargetMatcherSpec(null, "com.example.PaymentGateway", "charge", Collections.emptyList()),
                RuleWhen.EXIT,
                RuleMode.TEST,
                RuleAction.INJECT,
                "Inject delay",
                HandlerSource.jexlExpr("true"));

        String supertypeHtml = BundleInspectorHtmlFormatter.formatRuleHtml(supertypeRule, true);
        assertTrue(supertypeHtml.contains("INJECT"));
        assertTrue(supertypeHtml.contains("DISABLED"));
        assertTrue(supertypeHtml.contains("com.example.PaymentGateway"));
        assertTrue(supertypeHtml.contains("Supertype"));
    }

    @Test
    void treePopupMenuWiresNewBundleListener() {
        BundleExplorerPanel panel = new BundleExplorerPanel(Collections.emptyList(), false);

        JPopupMenu disabledPopup = panel.buildTreePopupMenu();
        JMenuItem disabledItem = findMenuItem(disabledPopup, "New Bundle...");
        assertNotNull(disabledItem);
        assertFalse(disabledItem.isEnabled());

        AtomicInteger calls = new AtomicInteger(0);
        panel.setNewBundleListener(calls::incrementAndGet);

        JPopupMenu enabledPopup = panel.buildTreePopupMenu();
        JMenuItem enabledItem = findMenuItem(enabledPopup, "New Bundle...");
        assertNotNull(enabledItem);
        assertTrue(enabledItem.isEnabled());

        enabledItem.doClick();
        assertEquals(1, calls.get());
    }

    private static JMenuItem findMenuItem(JPopupMenu popup, String text) {
        for (Component comp : popup.getComponents()) {
            if (comp instanceof JMenuItem) {
                JMenuItem item = (JMenuItem) comp;
                if (text.equals(item.getText())) {
                    return item;
                }
            }
        }
        return null;
    }
}
