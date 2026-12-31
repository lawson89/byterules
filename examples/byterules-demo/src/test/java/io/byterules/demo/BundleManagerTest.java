package io.byterules.demo;

import io.byterules.demo.bundle.BundleDescriptor;
import io.byterules.demo.bundle.BundleManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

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
        String afterDisable = normalizeLineEndings(new String(Files.readAllBytes(manifest), StandardCharsets.UTF_8));
        assertTrue(afterDisable.contains("# Header comment"));
        assertTrue(afterDisable.contains("enabled = false # keep comment"));
        assertTrue(afterDisable.contains("[[rules]]\nid = \"r1\"\nenabled = true"));
        Path triggerFile = tempDir.resolve(BundleManager.RELOAD_TRIGGER_FILENAME);
        assertTrue(Files.isRegularFile(triggerFile));
        long firstTouchMillis = Files.getLastModifiedTime(triggerFile).toMillis();

        BundleDescriptor reEnabled = manager.toggleBundle("sample-bundle");
        assertTrue(reEnabled.isEnabled());
        String afterEnable = normalizeLineEndings(new String(Files.readAllBytes(manifest), StandardCharsets.UTF_8));
        assertTrue(afterEnable.contains("enabled = true # keep comment"));
        long secondTouchMillis = Files.getLastModifiedTime(triggerFile).toMillis();
        assertTrue(secondTouchMillis > firstTouchMillis);

        // Rapid back-to-back toggle preserves monotonic .reload timestamps and leaves no temp files
        BundleDescriptor toggledAgain = manager.toggleBundle("sample-bundle");
        assertFalse(toggledAgain.isEnabled());
        long thirdTouchMillis = Files.getLastModifiedTime(triggerFile).toMillis();
        assertTrue(thirdTouchMillis > secondTouchMillis);
        try (Stream<Path> files = Files.list(tempDir.resolve("sample-bundle"))) {
            assertTrue(files.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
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

    @Test
    void handlesCommentedBundleHeaderMultilineStringsAndArraysAtomically() throws Exception {
        Path bundleDir = tempDir.resolve("complex-bundle");
        Files.createDirectories(bundleDir);
        Path manifest = bundleDir.resolve("bundle.toml");
        String toml = ""
                + "[bundle] # inline header comment\n"
                + "id = \"complex\"\n"
                + "name = \"Complex\"\n"
                + "version = \"1.0.0\"\n"
                + "description = \"\"\"\n"
                + "[other]\n"
                + "enabled = true\n"
                + "\"\"\"\n"
                + "notes = '''\n"
                + "[fake]\n"
                + "enabled = true\n"
                + "'''\n"
                + "tags = [\n"
                + "  \"alpha\",\n"
                + "  \"beta\"\n"
                + "]\n"
                + "enabled = true\n\n"
                + "[[rules]]\n"
                + "id = \"r1\"\n"
                + "class = \"com.example.Foo\"\n"
                + "method = \"bar\"\n"
                + "when = \"ENTRY\"\n"
                + "action = \"AUDIT\"\n"
                + "expr = \"false\"\n";
        Files.write(manifest, toml.getBytes(StandardCharsets.UTF_8));

        BundleManager manager = new BundleManager(tempDir);
        BundleDescriptor toggled = manager.toggleBundle("complex-bundle");
        assertFalse(toggled.isEnabled());

        String updated = normalizeLineEndings(new String(Files.readAllBytes(manifest), StandardCharsets.UTF_8));
        assertTrue(updated.contains("[other]\nenabled = true\n"));
        assertTrue(updated.contains("[fake]\nenabled = true\n"));
        assertTrue(updated.contains("]\nenabled = false\n"));

        try (Stream<Path> files = Files.list(bundleDir)) {
            assertTrue(files.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
    }

    private static String normalizeLineEndings(String text) {
        return text.replace("\r\n", "\n");
    }
}
