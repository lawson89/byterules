package io.byterules.studio.ui;

import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleBundle;
import io.byterules.studio.authoring.NewRuleRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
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
}
