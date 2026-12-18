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
        Path manifest = DemoTestResources.copyTo(
                "fixtures/bundles/sample-bundle/bundle.toml",
                tempDir.resolve("sample-bundle").resolve("bundle.toml"));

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
        Path manifest = DemoTestResources.copyTo(
                "fixtures/bundles/no-enabled/bundle.toml",
                tempDir.resolve("no-enabled").resolve("bundle.toml"));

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
