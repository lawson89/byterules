package io.byterules.agent.watch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebouncedWatchServiceTest {

    @Test
    void coalescesRapidWritesAndAtomicRenamesAndIgnoresSwapFiles(@TempDir Path tempDir) throws Exception {
        Path bundleDir = tempDir.resolve("my-bundle");
        Path handlersDir = bundleDir.resolve("handlers");
        Files.createDirectories(handlersDir);
        Path manifest = bundleDir.resolve("bundle.toml");
        Files.write(manifest, "[bundle]\nid='b'\nname='B'\nversion='1.0.0'".getBytes(StandardCharsets.UTF_8));

        AtomicInteger reloadCount = new AtomicInteger(0);
        CountDownLatch firstReload = new CountDownLatch(1);

        try (DebouncedWatchService watcher = new DebouncedWatchService(bundleDir, 120L, new Runnable() {
            @Override
            public void run() {
                reloadCount.incrementAndGet();
                firstReload.countDown();
            }
        })) {
            watcher.start(Collections.singletonList(handlersDir));
            assertTrue(watcher.isRunning());

            // Swap file should be ignored
            Files.write(bundleDir.resolve("bundle.toml.swp"), "swap".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(250L);
            assertEquals(0, reloadCount.get());

            // Rapid burst of writes + atomic rename should coalesce into 1 callback
            Files.write(manifest, "[bundle]\nid='b'\nname='B'\nversion='1.0.1'".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(20L);
            Files.write(handlersDir.resolve("MyRule.java"), "class MyRule {}".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(20L);
            Path tmpAtomic = bundleDir.resolve("bundle.toml.tmp");
            Files.write(tmpAtomic, "[bundle]\nid='b'\nname='B'\nversion='1.0.2'".getBytes(StandardCharsets.UTF_8));
            Files.move(tmpAtomic, manifest, StandardCopyOption.REPLACE_EXISTING);

            assertTrue(firstReload.await(5L, TimeUnit.SECONDS));
            Thread.sleep(250L);
            assertEquals(1, reloadCount.get());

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
        try (DebouncedWatchService watcher = new DebouncedWatchService(bundleDir, 80L, () -> {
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
            int countBeforeStaleWrite = reloadCount.get();
            Files.write(extraDir.resolve("Ignored.java"), "class Ignored {}".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(220L);
            assertEquals(countBeforeStaleWrite, reloadCount.get());

            // Create a brand-new nested subdirectory under handlers and add a .java file
            Path newlyCreatedSubdir = nestedHandlers.resolve("sub");
            Files.createDirectories(newlyCreatedSubdir);
            Thread.sleep(100L);
            Files.write(newlyCreatedSubdir.resolve("SubGuard.java"), "class SubGuard {}".getBytes(StandardCharsets.UTF_8));
            assertTrue(secondReload.await(5L, TimeUnit.SECONDS));
        }
    }
}