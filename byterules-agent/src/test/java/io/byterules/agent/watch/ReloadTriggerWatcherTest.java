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
        CountDownLatch reloadLatch = new CountDownLatch(1);
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, () -> {
            reloads.incrementAndGet();
            reloadLatch.countDown();
        })) {
            watcher.start();
            assertTrue(watcher.isRunning());
            Thread.sleep(150L);
            assertEquals(0, reloads.get());

            touchTrigger(trigger, "updated-after-start\n");
            assertTrue(reloadLatch.await(3, TimeUnit.SECONDS));
            assertEquals(1, reloads.get());
        }
    }

    @Test
    void creatingAndRepeatedlyUpdatingReloadFileTriggersReloadsWithoutDeletingFile() throws Exception {
        Path bundleDir = tempDir.resolve("bundle-touch");
        Files.createDirectories(bundleDir);
        Path trigger = bundleDir.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME);

        AtomicInteger reloads = new AtomicInteger();
        CountDownLatch firstReload = new CountDownLatch(1);
        CountDownLatch secondReload = new CountDownLatch(2);
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, () -> {
            reloads.incrementAndGet();
            firstReload.countDown();
            secondReload.countDown();
        })) {
            watcher.start();

            touchTrigger(trigger, "1\n");
            assertTrue(firstReload.await(3, TimeUnit.SECONDS));
            assertTrue(Files.exists(trigger));

            touchTrigger(trigger, "2\n");
            assertTrue(secondReload.await(3, TimeUnit.SECONDS));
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
        CountDownLatch recreatedLatch = new CountDownLatch(1);
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, () -> {
            reloads.incrementAndGet();
            recreatedLatch.countDown();
        })) {
            watcher.start();
            Files.delete(trigger);
            Thread.sleep(150L);
            assertEquals(0, reloads.get());

            Files.write(trigger, "recreated\n".getBytes(StandardCharsets.UTF_8));
            assertTrue(recreatedLatch.await(3, TimeUnit.SECONDS));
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
        CountDownLatch latchA = new CountDownLatch(1);
        CountDownLatch latchB = new CountDownLatch(2);
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(
                Arrays.asList(rootA, manifestB, rootB),
                25L,
                () -> {
                    reloads.incrementAndGet();
                    latchA.countDown();
                    latchB.countDown();
                })) {
            assertEquals(
                    Arrays.asList(
                            rootA.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME).toAbsolutePath().normalize(),
                            rootB.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME).toAbsolutePath().normalize()),
                    watcher.getTriggerFiles());

            watcher.start();
            touchTrigger(rootA.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME), "a\n");
            assertTrue(latchA.await(3, TimeUnit.SECONDS));

            touchTrigger(rootB.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME), "b\n");
            assertTrue(latchB.await(3, TimeUnit.SECONDS));
            assertEquals(2, reloads.get());
        }
    }

    @Test
    void onReloadExceptionDoesNotKillPollingLoop() throws Exception {
        Path bundleDir = tempDir.resolve("bundle-error");
        Files.createDirectories(bundleDir);
        Path trigger = bundleDir.resolve(ReloadTriggerWatcher.RELOAD_TRIGGER_FILENAME);

        AtomicInteger calls = new AtomicInteger();
        CountDownLatch firstCall = new CountDownLatch(1);
        CountDownLatch secondCall = new CountDownLatch(1);
        try (ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, () -> {
            int attempt = calls.incrementAndGet();
            if (attempt == 1) {
                firstCall.countDown();
                throw new RuntimeException("boom");
            }
            secondCall.countDown();
        })) {
            watcher.start();
            touchTrigger(trigger, "first\n");
            assertTrue(firstCall.await(3, TimeUnit.SECONDS));

            touchTrigger(trigger, "second\n");
            assertTrue(secondCall.await(3, TimeUnit.SECONDS));
            assertEquals(2, calls.get());
        }
    }

    @Test
    void stopAndCloseTerminatePollerIdempotently() throws Exception {
        Path bundleDir = tempDir.resolve("bundle-stop");
        Files.createDirectories(bundleDir);

        ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundleDir, 25L, () -> {
        });
        assertFalse(watcher.isRunning());
        watcher.stop();
        watcher.start();
        watcher.start();
        assertTrue(watcher.isRunning());
        watcher.stop();
        assertFalse(watcher.isRunning());
        watcher.close();
        assertFalse(watcher.isRunning());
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
