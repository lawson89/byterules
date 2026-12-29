package io.byterules.agent.watch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebouncedWatchServiceTest {

    @Test
    void ignoresSwapAndTempFiles(@TempDir Path tempDir) throws Exception {
        Path bundleDir = tempDir.resolve("swap-bundle");
        Files.createDirectories(bundleDir);
        Path manifest = bundleDir.resolve("bundle.toml");
        Files.write(manifest, "[bundle]\nid='b'\nname='B'\nversion='1.0.0'".getBytes(StandardCharsets.UTF_8));

        AtomicInteger reloadCount = new AtomicInteger(0);
        CountDownLatch reloadLatch = new CountDownLatch(1);

        try (DebouncedWatchService watcher = new DebouncedWatchService(bundleDir, 80L, () -> {
            reloadCount.incrementAndGet();
            reloadLatch.countDown();
        })) {
            watcher.start();
            assertTrue(watcher.isRunning());

            Files.write(bundleDir.resolve("bundle.toml.swp"), "swap".getBytes(StandardCharsets.UTF_8));
            Files.write(bundleDir.resolve("bundle.toml.tmp"), "temp".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(250L);
            assertEquals(0, reloadCount.get());

            // Prove watcher is active and selectively ignores temp files
            Files.write(manifest, "[bundle]\nid='b'\nname='B'\nversion='1.0.1'".getBytes(StandardCharsets.UTF_8));
            assertTrue(reloadLatch.await(5L, TimeUnit.SECONDS));
            assertEquals(1, reloadCount.get());
        }
    }

    @Test
    void coalescesRapidWritesAndAtomicRenames(@TempDir Path tempDir) throws Exception {
        Path bundleDir = tempDir.resolve("my-bundle");
        Path handlersDir = bundleDir.resolve("handlers");
        Files.createDirectories(handlersDir);
        Path manifest = bundleDir.resolve("bundle.toml");
        Path handlerFile = handlersDir.resolve("MyRule.java");
        Files.write(manifest, "[bundle]\nid='b'\nname='B'\nversion='1.0.0'".getBytes(StandardCharsets.UTF_8));

        AtomicInteger reloadCount = new AtomicInteger(0);
        CountDownLatch firstReload = new CountDownLatch(1);
        AtomicReference<String> observedManifest = new AtomicReference<>("");
        AtomicBoolean observedHandlerExists = new AtomicBoolean(false);

        try (DebouncedWatchService watcher = new DebouncedWatchService(bundleDir, 500L, () -> {
            reloadCount.incrementAndGet();
            try {
                observedManifest.set(new String(Files.readAllBytes(manifest), StandardCharsets.UTF_8));
                observedHandlerExists.set(Files.exists(handlerFile));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
            firstReload.countDown();
        })) {
            watcher.start(Collections.singletonList(handlersDir));
            assertTrue(watcher.isRunning());

            // Rapid burst of writes + atomic rename should coalesce into 1 callback
            Files.write(manifest, "[bundle]\nid='b'\nname='B'\nversion='1.0.1'".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(10L);
            Files.write(handlerFile, "class MyRule {}".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(10L);
            Path tmpAtomic = bundleDir.resolve("bundle.toml.tmp");
            Files.write(tmpAtomic, "[bundle]\nid='b'\nname='B'\nversion='1.0.2'".getBytes(StandardCharsets.UTF_8));
            Files.move(tmpAtomic, manifest, StandardCopyOption.REPLACE_EXISTING);

            assertTrue(firstReload.await(5L, TimeUnit.SECONDS));
            Thread.sleep(650L);
            assertEquals(1, reloadCount.get());
            assertTrue(observedManifest.get().contains("version='1.0.2'"));
            assertTrue(observedHandlerExists.get());

            watcher.stop();
            assertFalse(watcher.isRunning());
        }
    }

    @Test
    void detectsNewBundleAddedUnderWatchedBundlesRoot(@TempDir Path tempDir) throws Exception {
        Path bundlesRoot = tempDir.resolve("bundles");
        Path existingBundle = bundlesRoot.resolve("existing");
        Files.createDirectories(existingBundle);
        Files.write(
                existingBundle.resolve("bundle.toml"),
                "[bundle]\nid='b1'\nname='B1'\nversion='1.0.0'".getBytes(StandardCharsets.UTF_8));

        CountDownLatch reloadLatch = new CountDownLatch(1);
        try (DebouncedWatchService watcher = new DebouncedWatchService(bundlesRoot, 100L, reloadLatch::countDown)) {
            watcher.start();
            assertTrue(watcher.isRunning());

            // Add a brand-new bundle directory containing bundle.toml
            Path newBundle = bundlesRoot.resolve("added-bundle");
            Files.createDirectories(newBundle);
            Files.write(
                    newBundle.resolve("bundle.toml"),
                    "[bundle]\nid='b2'\nname='B2'\nversion='1.0.0'".getBytes(StandardCharsets.UTF_8));

            assertTrue(reloadLatch.await(5L, TimeUnit.SECONDS));
        }
    }

    @Test
    void watchesNestedHandlerSubdirectoriesAndCancelsStaleWatchKeys(@TempDir Path tempDir) throws Exception {
        Path bundleDir = tempDir.resolve("nested-bundle");
        Path nestedHandlers = bundleDir.resolve("handlers").resolve("deep").resolve("pkg");
        Files.createDirectories(nestedHandlers);
        Files.write(
                bundleDir.resolve("bundle.toml"),
                "[bundle]\nid='b'\nname='B'\nversion='1.0.0'".getBytes(StandardCharsets.UTF_8));

        Path extraDir = tempDir.resolve("extra-dir");
        Files.createDirectories(extraDir);

        AtomicInteger reloadCount = new AtomicInteger(0);
        CountDownLatch firstReload = new CountDownLatch(1);
        CountDownLatch secondReload = new CountDownLatch(2);
        try (DebouncedWatchService watcher = new DebouncedWatchService(bundleDir, 150L, () -> {
            reloadCount.incrementAndGet();
            firstReload.countDown();
            secondReload.countDown();
        })) {
            watcher.start(Collections.singletonList(extraDir));
            assertTrue(watcher.isRunning());

            // Modify file in pre-existing nested handlers subdirectory
            Files.write(nestedHandlers.resolve("DeepGuard.java"), "class DeepGuard {}".getBytes(StandardCharsets.UTF_8));
            assertTrue(firstReload.await(5L, TimeUnit.SECONDS));

            // Remove extraDir from watched directories via updateWatchedDirectories
            watcher.updateWatchedDirectories(Collections.emptyList());
            assertFalse(watcher.getRegisteredDirectoriesSnapshot().contains(extraDir.toAbsolutePath().normalize()));
            int countBeforeStaleWrite = reloadCount.get();
            Files.write(extraDir.resolve("Ignored.java"), "class Ignored {}".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(350L);
            assertEquals(countBeforeStaleWrite, reloadCount.get());

            // Create a brand-new nested subdirectory under handlers and add a .java file
            Path newlyCreatedSubdir = nestedHandlers.resolve("sub");
            Files.createDirectories(newlyCreatedSubdir);
            Thread.sleep(100L);
            Files.write(newlyCreatedSubdir.resolve("SubGuard.java"), "class SubGuard {}".getBytes(StandardCharsets.UTF_8));
            assertTrue(secondReload.await(5L, TimeUnit.SECONDS));
        }
    }

    @Test
    void stopAwaitsInFlightCallbackWithoutDeadlockWhenUpdatingDirectories(@TempDir Path tempDir) throws Exception {
        Path bundleDir = tempDir.resolve("stop-bundle");
        Files.createDirectories(bundleDir);
        Path manifest = bundleDir.resolve("bundle.toml");
        Files.write(manifest, "[bundle]\nid='b'\nname='B'\nversion='1.0.0'".getBytes(StandardCharsets.UTF_8));

        CountDownLatch callbackStarted = new CountDownLatch(1);
        CountDownLatch allowCallbackFinish = new CountDownLatch(1);
        AtomicBoolean callbackFinished = new AtomicBoolean(false);
        AtomicReference<DebouncedWatchService> watcherRef = new AtomicReference<>();

        DebouncedWatchService watcher = new DebouncedWatchService(bundleDir, 50L, () -> {
            callbackStarted.countDown();
            try {
                allowCallbackFinish.await(2L, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            DebouncedWatchService w = watcherRef.get();
            if (w != null) {
                w.updateWatchedDirectories(Collections.singletonList(bundleDir));
            }
            callbackFinished.set(true);
        });
        watcherRef.set(watcher);

        watcher.start();
        Files.write(manifest, "[bundle]\nid='b'\nname='B'\nversion='1.0.1'".getBytes(StandardCharsets.UTF_8));
        assertTrue(callbackStarted.await(5L, TimeUnit.SECONDS));

        CountDownLatch stopFinished = new CountDownLatch(1);
        Thread stopper = new Thread(() -> {
            watcher.stop();
            stopFinished.countDown();
        }, "test-watcher-stopper");
        stopper.start();

        Thread.sleep(100L);
        allowCallbackFinish.countDown();

        assertTrue(stopFinished.await(5L, TimeUnit.SECONDS));
        assertTrue(callbackFinished.get());
        assertFalse(watcher.isRunning());
    }

    @Test
    void handleOverflowRecoversMissedSubdirectories(@TempDir Path tempDir) throws Exception {
        Path bundleDir = tempDir.resolve("overflow-bundle");
        Files.createDirectories(bundleDir);
        Files.write(
                bundleDir.resolve("bundle.toml"),
                "[bundle]\nid='b'\nname='B'\nversion='1.0.0'".getBytes(StandardCharsets.UTF_8));

        try (DebouncedWatchService bundleWatcher = new DebouncedWatchService(bundleDir, 100L, () -> { })) {
            bundleWatcher.start();
            Path missedSubdir = bundleDir.resolve("handlers").resolve("missed").toAbsolutePath().normalize();
            Files.createDirectories(missedSubdir);
            bundleWatcher.handleOverflow(bundleDir);
            Set<Path> watched = bundleWatcher.getRegisteredDirectoriesSnapshot();
            assertTrue(watched.contains(missedSubdir));
        }

        Path containerRoot = tempDir.resolve("overflow-root");
        Files.createDirectories(containerRoot);
        try (DebouncedWatchService rootWatcher = new DebouncedWatchService(containerRoot, 100L, () -> { })) {
            rootWatcher.start();
            Path newBundle = containerRoot.resolve("new-bundle").toAbsolutePath().normalize();
            Path newHandlers = newBundle.resolve("handlers").toAbsolutePath().normalize();
            Files.createDirectories(newHandlers);
            Files.write(
                    newBundle.resolve("bundle.toml"),
                    "[bundle]\nid='nb'\nname='NB'\nversion='1.0.0'".getBytes(StandardCharsets.UTF_8));
            rootWatcher.handleOverflow(containerRoot);
            Set<Path> watched = rootWatcher.getRegisteredDirectoriesSnapshot();
            assertTrue(watched.contains(newBundle));
            assertTrue(watched.contains(newHandlers));
        }
    }
}