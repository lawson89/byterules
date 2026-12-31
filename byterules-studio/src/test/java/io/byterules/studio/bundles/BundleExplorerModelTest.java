package io.byterules.studio.bundles;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
}
