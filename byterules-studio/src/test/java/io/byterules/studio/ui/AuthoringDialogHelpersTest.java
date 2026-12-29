package io.byterules.studio.ui;

import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleBundle;
import io.byterules.studio.authoring.NewRuleRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import java.awt.Color;
import java.awt.Component;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthoringDialogHelpersTest {

    @Test
    void formatsLiveOutputPathPreview() {
        String preview = NewBundleDialog.formatOutputPathPreview("/tmp/bundles", "com.acme.sec");
        assertTrue(preview.startsWith("Will create: "));
        assertTrue(preview.endsWith("com.acme.sec" + File.separator + "bundle.toml"));

        String blank = NewBundleDialog.formatOutputPathPreview("", "");
        assertTrue(blank.contains("<parentDir>"));
        assertTrue(blank.contains("<bundleId>"));
    }

    @Test
    void providesDynamicTargetAndHandlerHints() {
        assertTrue(NewRuleDialog.targetPlaceholderForKind(NewRuleRequest.TargetKind.CLASSES).contains("ProcessBuilder"));
        assertTrue(NewRuleDialog.targetPlaceholderForKind(NewRuleRequest.TargetKind.SUPERTYPE).contains("Statement"));
        assertTrue(NewRuleDialog.targetPlaceholderForKind(NewRuleRequest.TargetKind.CLASS_REGEX).contains("Service"));

        assertTrue(NewRuleDialog.targetHintForKind(NewRuleRequest.TargetKind.SUPERTYPE).contains("implementing"));
        assertTrue(NewRuleDialog.targetHintForKind(NewRuleRequest.TargetKind.CLASS_REGEX).contains("regex"));
        assertTrue(NewRuleDialog.targetHintForKind(NewRuleRequest.TargetKind.CLASSES).contains("exact"));

        assertTrue(NewRuleDialog.handlerHintForType(HandlerSourceType.JEXL_EXPR).contains("Inline"));
        assertTrue(NewRuleDialog.handlerHintForType(HandlerSourceType.JEXL_SCRIPT).contains(".jexl"));
        assertTrue(NewRuleDialog.handlerHintForType(HandlerSourceType.JAVA_FILE).contains("Janino"));
    }

    @Test
    void escapesHtmlAndFormatsHexColors() {
        assertEquals("&lt;b&gt;a &amp; b&lt;/b&gt;", DialogFormHelper.escapeHtml("<b>a & b</b>"));
        assertEquals("", DialogFormHelper.escapeHtml(null));
        assertEquals("#dc4b4b", DialogFormHelper.toHexColor(new Color(220, 75, 75), "#000000"));
        assertEquals("#abcdef", DialogFormHelper.toHexColor(null, "#abcdef"));
    }

    @Test
    void validatesQuickReferenceBundleTomlSnippets(@TempDir Path tempDir) throws Exception {
        Path scriptsDir = tempDir.resolve("scripts");
        Path handlersDir = tempDir.resolve("handlers");
        Files.createDirectories(scriptsDir);
        Files.createDirectories(handlersDir);
        Files.write(scriptsDir.resolve("check-service.jexl"), new byte[0]);
        Files.write(handlersDir.resolve("RedactPiiHandler.java"), new byte[0]);

        List<String> snippets = QuickReferencePanel.bundleTomlSnippets();
        assertTrue(snippets.size() >= 2);
        String header = snippets.get(0);
        assertTrue(header.startsWith("[bundle]"));

        BundleLoader loader = new BundleLoader();
        for (int i = 1; i < snippets.size(); i++) {
            String ruleSnippet = snippets.get(i);
            String fullToml = header + "\n\n" + ruleSnippet + "\n";
            RuleBundle bundle = loader.parseBundle(fullToml, tempDir, true);
            assertEquals(1, bundle.getRules().size(), "Expected snippet to parse cleanly:\n" + ruleSnippet);
        }

        for (String helperSnippet : QuickReferencePanel.helperSnippets()) {
            assertTrue(!helperSnippet.contains("proc.isShell(proc.command(self, args))"),
                    "proc.isShell should receive a single executable element, not List<String>: " + helperSnippet);
            if (helperSnippet.contains("proc.isShell(proc.command(")) {
                assertTrue(helperSnippet.contains("[0])"),
                        "proc.isShell should index the first command element: " + helperSnippet);
            }
        }
    }

    @Test
    void quickReferenceCardsTrackViewportWidthWithoutClipping() {
        QuickReferencePanel panel = new QuickReferencePanel(snippet -> {
            // no-op
        });
        panel.setSize(340, 600);
        panel.doLayout();

        JTabbedPane tabbedPane = null;
        for (Component comp : panel.getComponents()) {
            if (comp instanceof JTabbedPane) {
                tabbedPane = (JTabbedPane) comp;
                break;
            }
        }
        assertTrue(tabbedPane != null, "Expected QuickReferencePanel to contain a JTabbedPane");
        assertEquals(3, tabbedPane.getTabCount());

        tabbedPane.setSize(328, 540);
        tabbedPane.doLayout();

        for (int i = 0; i < tabbedPane.getTabCount(); i++) {
            tabbedPane.setSelectedIndex(i);
            Component tabComp = tabbedPane.getComponentAt(i);
            assertTrue(tabComp instanceof JScrollPane, "Expected tab " + i + " to be a JScrollPane");
            JScrollPane scroll = (JScrollPane) tabComp;
            scroll.setSize(320, 500);
            scroll.doLayout();

            JViewport viewport = scroll.getViewport();
            viewport.doLayout();
            Component view = viewport.getView();
            assertTrue(view instanceof Scrollable, "Expected tab " + i + " view to implement Scrollable");
            Scrollable scrollable = (Scrollable) view;
            assertTrue(scrollable.getScrollableTracksViewportWidth(),
                    "Tab " + i + " must track viewport width");
            assertTrue(!scrollable.getScrollableTracksViewportHeight(),
                    "Tab " + i + " must not track viewport height");

            view.setSize(viewport.getWidth(), Math.max(viewport.getHeight(), view.getPreferredSize().height));
            view.doLayout();
            assertEquals(viewport.getWidth(), view.getWidth(),
                    "Tab " + i + " view width should equal viewport width");
            assertEquals(0, viewport.getViewPosition().x,
                    "Tab " + i + " viewport must not scroll horizontally");

            JPanel listPanel = (JPanel) view;
            int viewWidth = listPanel.getWidth();
            for (Component child : listPanel.getComponents()) {
                if (!child.isOpaque()) {
                    continue;
                }
                assertTrue(child.getX() >= 0,
                        "Card left edge clipped in tab " + i + ": x=" + child.getX());
                assertTrue(child.getX() + child.getWidth() <= viewWidth,
                        "Card right edge clipped in tab " + i + ": right=" + (child.getX() + child.getWidth())
                                + ", viewWidth=" + viewWidth);
                assertTrue(child.getMaximumSize().height > 180
                                || child.getMaximumSize().height == child.getPreferredSize().height,
                        "Card in tab " + i + " must not be capped at 180px max height");
            }
        }
    }
}
