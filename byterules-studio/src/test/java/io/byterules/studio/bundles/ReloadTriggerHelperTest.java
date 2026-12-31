package io.byterules.studio.bundles;

import io.byterules.agent.watch.ReloadTriggerWatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReloadTriggerHelperTest {

    @TempDir
    Path tempDir;

    @Test
    void touchesDirectoryAndManifestParentRootsWithDeduplicationAndMonotonicMtime() throws Exception {
        Path rootA = tempDir.resolve("root-a");
        Path rootB = tempDir.resolve("root-b");
        Files.createDirectories(rootA);
        Files.createDirectories(rootB);
        Path manifestB = rootB.resolve("bundle.toml");
        Files.write(manifestB, "[bundle]\nid = \"b\"\nname = \"B\"\nversion = \"1.0.0\"\n".getBytes(StandardCharsets.UTF_8));

        ReloadTriggerHelper.TriggerReloadResult first = ReloadTriggerHelper.touchReloadTriggers(
                Arrays.asList(rootA, manifestB, rootB));
        assertTrue(first.isSuccess());
        assertFalse(first.isEmpty());
        assertTrue(first.getErrors().isEmpty());
        assertEquals(
                Arrays.asList(
                        rootA.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME).toAbsolutePath().normalize(),
                        rootB.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME).toAbsolutePath().normalize()),
                first.getTouchedFiles());

        Path triggerA = rootA.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME);
        assertTrue(Files.isRegularFile(triggerA));
        long firstMillis = Files.getLastModifiedTime(triggerA).toMillis();

        ReloadTriggerHelper.TriggerReloadResult second = ReloadTriggerHelper.touchReloadTriggers(
                Collections.singletonList(rootA));
        assertTrue(second.isSuccess());
        long secondMillis = Files.getLastModifiedTime(triggerA).toMillis();
        assertTrue(secondMillis > firstMillis);
    }

    @Test
    void handlesEmptyRootsAndReportsMissingDirectoryErrorsGracefully() throws Exception {
        ReloadTriggerHelper.TriggerReloadResult empty = ReloadTriggerHelper.touchReloadTriggers(
                Collections.<Path>emptyList());
        assertTrue(empty.isEmpty());
        assertFalse(empty.isSuccess());
        assertTrue(empty.getErrors().isEmpty());

        Path validRoot = tempDir.resolve("valid-root");
        Path missingRoot = tempDir.resolve("missing-root");
        Files.createDirectories(validRoot);

        ReloadTriggerHelper.TriggerReloadResult partial = ReloadTriggerHelper.touchReloadTriggers(
                Arrays.asList(validRoot, missingRoot));
        assertFalse(partial.isSuccess());
        assertFalse(partial.isEmpty());
        assertEquals(1, partial.getTouchedFiles().size());
        assertEquals(1, partial.getErrors().size());
        assertTrue(partial.getErrors().get(0).contains("missing-root"));
        assertTrue(Files.isRegularFile(validRoot.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME)));
        assertFalse(Files.exists(missingRoot));
    }
}
