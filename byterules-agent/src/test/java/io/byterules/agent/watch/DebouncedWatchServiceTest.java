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
        Path rulesFile = tempDir.resolve("rules.toml");
        Files.write(rulesFile, "[[rules]]".getBytes(StandardCharsets.UTF_8));
        Path handlersDir = tempDir.resolve("handlers");
        Files.createDirectories(handlersDir);

        AtomicInteger reloadCount = new AtomicInteger(0);
        CountDownLatch firstReload = new CountDownLatch(1);

        try (DebouncedWatchService watcher = new DebouncedWatchService(rulesFile, 120L, new Runnable() {
            @Override
            public void run() {
                reloadCount.incrementAndGet();
                firstReload.countDown();
            }
        })) {
            watcher.start(Collections.singletonList(handlersDir));
            assertTrue(watcher.isRunning());

            // Swap file should be ignored
            Files.write(tempDir.resolve("rules.toml.swp"), "swap".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(250L);
            assertEquals(0, reloadCount.get());

            // Rapid burst of writes + atomic rename should coalesce into 1 callback
            Files.write(rulesFile, "[[rules]]\n# edit 1".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(20L);
            Files.write(handlersDir.resolve("MyRule.java"), "class MyRule {}".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(20L);
            Path tmpAtomic = tempDir.resolve("rules.toml.tmp");
            Files.write(tmpAtomic, "[[rules]]\n# edit 2".getBytes(StandardCharsets.UTF_8));
            Files.move(tmpAtomic, rulesFile, StandardCopyOption.REPLACE_EXISTING);

            assertTrue(firstReload.await(5L, TimeUnit.SECONDS));
            Thread.sleep(250L);
            assertEquals(1, reloadCount.get());

            watcher.stop();
            assertFalse(watcher.isRunning());
        }
    }
}
