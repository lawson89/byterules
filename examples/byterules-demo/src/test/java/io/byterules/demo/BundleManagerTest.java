package io.byterules.demo;

import io.byterules.demo.bundle.BundleDescriptor;
import io.byterules.demo.bundle.BundleManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BundleManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void listsBundlesAndTogglesEnabledWithoutCorruptingCommentsOrRules() throws Exception {
        Path bundleDir = tempDir.resolve("sample-bundle");
        Files.createDirectories(bundleDir);
        Path manifest = bundleDir.resolve("bundle.toml");
        String original = "# Header comment\n"
                + "[bundle]\n"
                + "id = \"io.byterules.test.sample\"\n"
                + "name = \"Sample Bundle\"\n"
                + "version = \"1.0.0\"\n"
                + "enabled = true # keep comment\n"
                + "\n"
                + "[[rules]]\n"
                + "id = \"r1\"\n"
                + "enabled = true\n"
                + "classes = [\"java.lang.Object\"]\n"
                + "method = \"toString\"\n"
                + "expr = \"false\"\n";
        Files.write(manifest, original.getBytes(StandardCharsets.UTF_8));

        BundleManager manager = new BundleManager(tempDir);
        List<BundleDescriptor> listed = manager.listBundles();
        assertEquals(1, listed.size());
        assertTrue(listed.get(0).isEnabled());
        assertEquals(1, listed.get(0).getRuleCount());

        BundleDescriptor disabled = manager.toggleBundle("sample-bundle");
        assertFalse(disabled.isEnabled());
        String afterDisable = new String(Files.readAllBytes(manifest), StandardCharsets.UTF_8);
        assertTrue(afterDisable.contains("# Header comment"));
        assertTrue(afterDisable.contains("enabled = false # keep comment"));
        assertTrue(afterDisable.contains("[[rules]]\nid = \"r1\"\nenabled = true"));

        BundleDescriptor reEnabled = manager.toggleBundle("sample-bundle");
        assertTrue(reEnabled.isEnabled());
        String afterEnable = new String(Files.readAllBytes(manifest), StandardCharsets.UTF_8);
        assertTrue(afterEnable.contains("enabled = true # keep comment"));
    }

    @Test
    void insertsEnabledInsideBundleSectionWhenMissingAndRejectsPathTraversal() throws Exception {
        Path bundleDir = tempDir.resolve("no-enabled");
        Files.createDirectories(bundleDir);
        Path manifest = bundleDir.resolve("bundle.toml");
        String original = "[bundle]\n"
                + "id = \"io.byterules.test.missing\"\n"
                + "name = \"Missing Enabled\"\n"
                + "version = \"1.0.0\"\n"
                + "\n"
                + "[[rules]]\n"
                + "id = \"r1\"\n"
                + "classes = [\"java.lang.Object\"]\n"
                + "method = \"toString\"\n"
                + "expr = \"false\"\n";
        Files.write(manifest, original.getBytes(StandardCharsets.UTF_8));

        BundleManager manager = new BundleManager(tempDir);
        BundleDescriptor updated = manager.setBundleEnabled("no-enabled", false);
        assertFalse(updated.isEnabled());
        String content = new String(Files.readAllBytes(manifest), StandardCharsets.UTF_8);
        assertTrue(content.contains("enabled = false"));
        assertTrue(content.indexOf("enabled = false") < content.indexOf("[[rules]]"));

        assertThrows(IllegalArgumentException.class, () -> manager.toggleBundle("../evil"));
        assertThrows(IllegalArgumentException.class, () -> manager.toggleBundle("a/b"));
        assertThrows(IllegalArgumentException.class, () -> manager.toggleBundle(""));
    }
}
