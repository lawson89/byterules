package io.byterules.studio.bundles;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BundleExplorerModelTest {

    @Test
    void loadsValidAndInvalidBundlesAndDetectsDuplicates(@TempDir Path tempDir) throws Exception {
        Path validDir = tempDir.resolve("valid-bundle");
        Files.createDirectories(validDir.resolve("handlers"));
        Files.write(validDir.resolve("handlers").resolve("DemoGuard.java"),
                ("import io.byterules.bootstrap.AbstractRuleHandler;\n"
                        + "import io.byterules.bootstrap.InvocationContext;\n"
                        + "public class DemoGuard extends AbstractRuleHandler {\n"
                        + "    public void onEnter(InvocationContext ctx) { enforce(ctx); }\n"
                        + "}\n").getBytes(StandardCharsets.UTF_8));
        Files.write(validDir.resolve("bundle.toml"),
                ("[bundle]\n"
                        + "id = 'valid-bundle'\n"
                        + "name = 'Valid Bundle'\n"
                        + "version = '1.0.0'\n"
                        + "enabled = true\n\n"
                        + "[[rules]]\n"
                        + "id = 'java-rule'\n"
                        + "when = 'ENTRY'\n"
                        + "mode = 'SECURITY'\n"
                        + "action = 'BLOCK'\n"
                        + "class = 'java.lang.String'\n"
                        + "method = 'trim'\n"
                        + "handler = 'handlers/DemoGuard.java'\n\n"
                        + "[[rules]]\n"
                        + "id = 'jexl-rule'\n"
                        + "when = 'ENTRY'\n"
                        + "mode = 'TEST'\n"
                        + "action = 'AUDIT'\n"
                        + "class = 'java.lang.String'\n"
                        + "method = 'isEmpty'\n"
                        + "expr = 'true'\n").getBytes(StandardCharsets.UTF_8));

        BundleExplorerService service = new BundleExplorerService();
        BundleWorkspaceSnapshot validSnapshot = service.loadAndValidate(
                Collections.singletonList(validDir),
                false);
        assertTrue(validSnapshot.isOverallValid(), validSnapshot.getOverallErrorMessage());
        assertEquals(1, validSnapshot.getEnabledBundleCount());
        assertEquals(1, validSnapshot.getTotalCompiledRules());
        assertEquals(1, validSnapshot.getEntries().size());
        BundleEntry validEntry = validSnapshot.getEntries().get(0);
        assertTrue(validEntry.isValid(), validEntry.getErrorMessage());
        assertTrue(validEntry.getManifestPreview().contains("valid-bundle"));
        assertTrue(BundleExplorerService.readSourcePreview(
                validEntry.getBundle().getRules().get(0).getHandlerSource()).contains("DemoGuard"));

        BundleWorkspaceSnapshot testModeSnapshot = service.loadAndValidate(
                Collections.singletonList(validDir),
                true);
        assertTrue(testModeSnapshot.isOverallValid(), testModeSnapshot.getOverallErrorMessage());
        assertEquals(2, testModeSnapshot.getTotalCompiledRules());

        Path brokenDir = tempDir.resolve("broken-bundle");
        Files.createDirectories(brokenDir);
        Files.write(brokenDir.resolve("bundle.toml"),
                ("[bundle]\n"
                        + "id = 'broken-bundle'\n"
                        + "name = 'Broken Bundle'\n"
                        + "version = '1.0.0'\n"
                        + "[[rules]]\n"
                        + "id = 'bad-rule'\n"
                        + "class = 'java.lang.String'\n"
                        + "method = 'trim'\n"
                        + "handler = 'handlers/Missing.java'\n").getBytes(StandardCharsets.UTF_8));

        BundleWorkspaceSnapshot mixedSnapshot = service.loadAndValidate(
                Arrays.asList(validDir, brokenDir),
                false);
        assertFalse(mixedSnapshot.isOverallValid());
        assertNotNull(mixedSnapshot.getOverallErrorMessage());
        assertEquals(2, mixedSnapshot.getEntries().size());
        assertTrue(mixedSnapshot.getEntries().get(0).isValid());
        assertFalse(mixedSnapshot.getEntries().get(1).isValid());

        Path emptyDir = tempDir.resolve("empty-bundles");
        Files.createDirectories(emptyDir);
        BundleWorkspaceSnapshot emptySnapshot = service.loadAndValidate(
                Collections.singletonList(emptyDir),
                false);
        assertFalse(emptySnapshot.isOverallValid());
        assertNotNull(emptySnapshot.getOverallErrorMessage());
        assertTrue(emptySnapshot.getOverallErrorMessage().contains("No rule bundles found"));
    }

    @Test
    void detectsDuplicateBundleIdsExcludesDisabledAndDeduplicatesPaths(@TempDir Path tempDir) throws Exception {
        Path bundleADir = tempDir.resolve("bundle-a");
        Files.createDirectories(bundleADir);
        Path bundleAManifest = bundleADir.resolve("bundle.toml");
        Files.write(bundleAManifest,
                ("[bundle]\n"
                        + "id = 'dup-id'\n"
                        + "name = 'Bundle A'\n"
                        + "version = '1.0.0'\n"
                        + "enabled = true\n\n"
                        + "[[rules]]\n"
                        + "id = 'r1'\n"
                        + "class = 'java.lang.String'\n"
                        + "method = 'trim'\n"
                        + "expr = 'true'\n").getBytes(StandardCharsets.UTF_8));

        BundleExplorerService service = new BundleExplorerService();
        BundleWorkspaceSnapshot dedupSnapshot = service.loadAndValidate(
                Arrays.asList(bundleADir, bundleAManifest),
                false);
        assertTrue(dedupSnapshot.isOverallValid(), dedupSnapshot.getOverallErrorMessage());
        assertEquals(1, dedupSnapshot.getEntries().size());
        assertEquals(1, dedupSnapshot.getEnabledBundleCount());
        assertEquals(1, dedupSnapshot.getTotalCompiledRules());

        Path disabledDir = tempDir.resolve("bundle-disabled");
        Files.createDirectories(disabledDir);
        Files.write(disabledDir.resolve("bundle.toml"),
                ("[bundle]\n"
                        + "id = 'disabled-id'\n"
                        + "name = 'Disabled Bundle'\n"
                        + "version = '1.0.0'\n"
                        + "enabled = false\n\n"
                        + "[[rules]]\n"
                        + "id = 'r-disabled'\n"
                        + "class = 'java.lang.String'\n"
                        + "method = 'trim'\n"
                        + "expr = 'true'\n").getBytes(StandardCharsets.UTF_8));

        BundleWorkspaceSnapshot disabledSnapshot = service.loadAndValidate(
                Arrays.asList(bundleADir, disabledDir),
                false);
        assertTrue(disabledSnapshot.isOverallValid(), disabledSnapshot.getOverallErrorMessage());
        assertEquals(2, disabledSnapshot.getEntries().size());
        assertEquals(1, disabledSnapshot.getEnabledBundleCount());
        assertEquals(1, disabledSnapshot.getTotalCompiledRules());

        Path bundleBDir = tempDir.resolve("bundle-b");
        Files.createDirectories(bundleBDir);
        Files.write(bundleBDir.resolve("bundle.toml"),
                ("[bundle]\n"
                        + "id = 'dup-id'\n"
                        + "name = 'Bundle B'\n"
                        + "version = '1.0.0'\n"
                        + "enabled = true\n").getBytes(StandardCharsets.UTF_8));

        BundleWorkspaceSnapshot dupSnapshot = service.loadAndValidate(
                Arrays.asList(bundleADir, bundleBDir),
                false);
        assertFalse(dupSnapshot.isOverallValid());
        assertNotNull(dupSnapshot.getOverallErrorMessage());
        assertTrue(dupSnapshot.getOverallErrorMessage().contains("Duplicate bundle id 'dup-id'"));
    }

    @Test
    void bundleEntryDisplayTitleAndManifestFallbackHelpers() {
        Path baseDir = Paths.get("bundles/demo");
        Path manifest = baseDir.resolve("bundle.toml");

        BundleMetadata namedMeta = new BundleMetadata(
                "demo-id", "Demo Display Name", "1.0.0", null, null, null,
                null, null, null, null, null, null, null,
                true, RuleMode.SECURITY, RuleAction.BLOCK, null);
        RuleBundle namedBundle = new RuleBundle(
                baseDir, manifest, namedMeta,
                Collections.<RuleDefinition>emptyList(),
                Collections.<RuleDefinition>emptyList());
        BundleEntry namedEntry = new BundleEntry(baseDir, manifest, namedBundle, true, 0, null, "");
        assertEquals("Demo Display Name", namedEntry.getDisplayTitle());
        assertEquals(manifest, namedEntry.resolveManifestOrDefault());

        BundleMetadata blankNameMeta = new BundleMetadata(
                "fallback-id", "   ", "1.0.0", null, null, null,
                null, null, null, null, null, null, null,
                true, RuleMode.SECURITY, RuleAction.BLOCK, null);
        RuleBundle blankNameBundle = new RuleBundle(
                baseDir, manifest, blankNameMeta,
                Collections.<RuleDefinition>emptyList(),
                Collections.<RuleDefinition>emptyList());
        BundleEntry blankNameEntry = new BundleEntry(baseDir, null, blankNameBundle, true, 0, null, "");
        assertEquals("fallback-id", blankNameEntry.getDisplayTitle());
        assertEquals(manifest, blankNameEntry.resolveManifestOrDefault());

        BundleEntry errorEntry = BundleEntry.error(baseDir, "boom");
        assertEquals("demo", errorEntry.getDisplayTitle());
        assertEquals(manifest, errorEntry.resolveManifestOrDefault());
        assertNull(errorEntry.getManifestPath());
    }
}
