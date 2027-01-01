package io.byterules.agent.watch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReloadTriggerWatcherTest {

    @TempDir
    Path tempDir;

    @Test
    void existingReloadFileAtStartupDoesNotTriggerSpuriousReload() throws Exception {
        Path bundleDir = tempDir.resolve("bundle-existing");
        Files.createDirectories(bundleDir);
        Path trigger = bundleDir.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME);
        Files.write(trigger, "initial\n".getBytes(StandardCharsets.UTF_8));

        AtomicInteger reloads = new AtomicInteger();
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, reloads::incrementAndGet)) {
            watcher.pollOnce();
            assertEquals(0, reloads.get());

            touchTrigger(trigger, "updated-after-start\n");
            watcher.pollOnce();
            assertEquals(1, reloads.get());
        }
    }

    @Test
    void creatingAndRepeatedlyUpdatingReloadFileTriggersReloadsWithoutDeletingFile() throws Exception {
        Path bundleDir = tempDir.resolve("bundle-touch");
        Files.createDirectories(bundleDir);
        Path trigger = bundleDir.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME);

        AtomicInteger reloads = new AtomicInteger();
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, reloads::incrementAndGet)) {
            touchTrigger(trigger, "1\n");
            watcher.pollOnce();
            assertTrue(Files.exists(trigger));
            assertEquals(1, reloads.get());

            touchTrigger(trigger, "2\n");
            watcher.pollOnce();
            assertTrue(Files.exists(trigger));
            assertEquals(2, reloads.get());
        }
    }

    @Test
    void deletingReloadFileDoesNotTriggerReloadUntilRecreated() throws Exception {
        Path bundleDir = tempDir.resolve("bundle-delete");
        Files.createDirectories(bundleDir);
        Path trigger = bundleDir.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME);
        Files.write(trigger, "seed\n".getBytes(StandardCharsets.UTF_8));

        AtomicInteger reloads = new AtomicInteger();
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, reloads::incrementAndGet)) {
            Files.delete(trigger);
            watcher.pollOnce();
            assertEquals(0, reloads.get());

            Files.write(trigger, "recreated\n".getBytes(StandardCharsets.UTF_8));
            watcher.pollOnce();
            assertEquals(1, reloads.get());
        }
    }

    @Test
    void watchesMultipleBundleRootsAndManifestFileParentAndDeduplicates() throws Exception {
        Path rootA = tempDir.resolve("root-a");
        Path rootB = tempDir.resolve("root-b");
        Files.createDirectories(rootA);
        Files.createDirectories(rootB);
        Path manifestB = rootB.resolve("bundle.toml");
        Files.write(manifestB, "[bundle]\nid = \"b\"\nname = \"B\"\nversion = \"1.0.0\"\n".getBytes(StandardCharsets.UTF_8));

        AtomicInteger reloads = new AtomicInteger();
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(
                Arrays.asList(rootA, manifestB, rootB),
                25L,
                reloads::incrementAndGet)) {
            assertEquals(
                    Arrays.asList(
                            rootA.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME).toAbsolutePath().normalize(),
                            rootB.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME).toAbsolutePath().normalize()),
                    watcher.getTriggerFiles());

            touchTrigger(rootA.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME), "a\n");
            watcher.pollOnce();
            assertEquals(1, reloads.get());

            touchTrigger(rootB.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME), "b\n");
            watcher.pollOnce();
            assertEquals(2, reloads.get());
        }
    }

    @Test
    void onReloadExceptionDoesNotKillPollingLoop() throws Exception {
        Path bundleDir = tempDir.resolve("bundle-error");
        Files.createDirectories(bundleDir);
        Path trigger = bundleDir.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME);

        AtomicInteger calls = new AtomicInteger();
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, () -> {
            if (calls.incrementAndGet() == 1) {
                throw new RuntimeException("boom");
            }
        })) {
            touchTrigger(trigger, "first\n");
            watcher.pollOnce();
            assertEquals(1, calls.get());

            touchTrigger(trigger, "second\n");
            watcher.pollOnce();
            assertEquals(2, calls.get());
        }
    }

    @Test
    void startsAndStopsCleanlyAndTriggersScheduledReload() throws Exception {
        Path bundleDir = tempDir.resolve("bundle-scheduled");
        Files.createDirectories(bundleDir);
        Path trigger = bundleDir.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME);

        AtomicInteger reloads = new AtomicInteger();
        CountDownLatch latch = new CountDownLatch(1);
        ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, () -> {
            reloads.incrementAndGet();
            latch.countDown();
        });
        assertFalse(watcher.isRunning());
        watcher.stop();
        watcher.start();
        watcher.start();
        assertTrue(watcher.isRunning());

        touchTrigger(trigger, "go\n");
        assertTrue(latch.await(3, TimeUnit.SECONDS));
        assertEquals(1, reloads.get());

        watcher.stop();
        assertFalse(watcher.isRunning());
        watcher.close();
        assertFalse(watcher.isRunning());
    }

    @Test
    void sameTimestampSizeChangeTriggersReload() throws Exception {
        Path bundleDir = tempDir.resolve("bundle-size-change");
        Files.createDirectories(bundleDir);
        Path trigger = bundleDir.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME);
        FileTime fixedTime = FileTime.fromMillis(1_700_000_000_000L);
        Files.write(trigger, "1\n".getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(trigger, fixedTime);

        AtomicInteger reloads = new AtomicInteger();
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, reloads::incrementAndGet)) {
            watcher.pollOnce();
            assertEquals(0, reloads.get());

            Files.write(trigger, "12345\n".getBytes(StandardCharsets.UTF_8));
            Files.setLastModifiedTime(trigger, fixedTime);
            watcher.pollOnce();
            assertEquals(1, reloads.get());
        }
    }

    @Test
    void touchTriggerFileCreatesParentsAndAdvancesTimestampMonotonically() throws Exception {
        Path nestedTrigger = tempDir.resolve("nested/dir").resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME);
        Path first = ReloadTriggerWatcher.touchTriggerFile(nestedTrigger);
        assertEquals(nestedTrigger, first);
        assertTrue(Files.isRegularFile(nestedTrigger));
        String content = new String(Files.readAllBytes(nestedTrigger), StandardCharsets.UTF_8);
        assertTrue(content.endsWith("\n"));
        long firstMillis = Files.getLastModifiedTime(nestedTrigger).toMillis();

        ReloadTriggerWatcher.touchTriggerFile(nestedTrigger);
        long secondMillis = Files.getLastModifiedTime(nestedTrigger).toMillis();
        assertTrue(secondMillis > firstMillis,
                "Expected monotonic lastModifiedTime bump: first=" + firstMillis + ", second=" + secondMillis);
    }

    private static void touchTrigger(Path trigger, String content) throws Exception {
        long previousMillis = 0L;
        if (Files.exists(trigger)) {
            previousMillis = Files.getLastModifiedTime(trigger).toMillis();
        }
        Files.write(trigger, content.getBytes(StandardCharsets.UTF_8));
        long nextMillis = Math.max(System.currentTimeMillis(), previousMillis + 10L);
        Files.setLastModifiedTime(trigger, FileTime.fromMillis(nextMillis));
    }
}