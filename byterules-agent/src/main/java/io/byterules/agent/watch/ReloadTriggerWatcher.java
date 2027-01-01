package io.byterules.agent.watch;

import io.byterules.agent.config.RuleFiles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Polls one or more {@code .reload} trigger files on a daemon scheduler and invokes a reload
 * callback when any trigger file is created or its modification time, size, or file key changes.
 */
public final class ReloadTriggerWatcher implements AutoCloseable {

    /** Default trigger filename placed next to bundle manifests or inside bundle roots. */
    public static final String RELOAD_TRIGGER_FILENAME = ".reload";

    /** Default polling interval in milliseconds when no positive interval is supplied. */
    public static final long DEFAULT_POLL_MS = 1000L;

    private static final Logger LOGGER = Logger.getLogger(ReloadTriggerWatcher.class.getName());
    private static final long SHUTDOWN_AWAIT_MILLIS = 1500L;

    private final List<Path> triggerFiles;
    private final long pollMillis;
    private final Runnable onReload;
    private final Object lifecycleLock = new Object();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Map<Path, TriggerSnapshot> baselineSnapshots = new HashMap<>();

    private ScheduledExecutorService executor;

    /**
     * Creates a watcher for a single bundle directory or manifest file.
     *
     * @param bundlePath bundle directory or manifest path
     * @param pollMillis polling interval in milliseconds (non-positive uses {@link #DEFAULT_POLL_MS})
     * @param onReload callback invoked when a trigger file change is detected
     */
    public ReloadTriggerWatcher(Path bundlePath, long pollMillis, Runnable onReload) {
        this(
                Collections.singletonList(Objects.requireNonNull(bundlePath, "bundlePath must not be null")),
                pollMillis,
                onReload);
    }

    /**
     * Creates a watcher for one or more bundle directories or manifest files.
     *
     * @param bundlePaths bundle directories or manifest paths
     * @param pollMillis polling interval in milliseconds (non-positive uses {@link #DEFAULT_POLL_MS})
     * @param onReload callback invoked when a trigger file change is detected
     */
    public ReloadTriggerWatcher(List<Path> bundlePaths, long pollMillis, Runnable onReload) {
        List<Path> normalized = RuleFiles.normalizeBundlePaths(bundlePaths);
        this.triggerFiles = resolveTriggerFiles(normalized);
        if (pollMillis <= 0L) {
            this.pollMillis = DEFAULT_POLL_MS;
        } else {
            this.pollMillis = pollMillis;
        }
        this.onReload = Objects.requireNonNull(onReload, "onReload must not be null");
        captureBaseline();
    }

    /**
     * Resolves deduplicated {@code .reload} trigger file paths for a collection of bundle paths.
     *
     * @param bundlePaths bundle directories or manifest paths (may be {@code null} or empty)
     * @return an unmodifiable list of normalized trigger file paths
     */
    public static List<Path> resolveTriggerFiles(Collection<Path> bundlePaths) {
        if (bundlePaths == null || bundlePaths.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Path> unique = new LinkedHashSet<>();
        for (Path bundlePath : bundlePaths) {
            if (bundlePath == null) {
                continue;
            }
            Path trigger = resolveTriggerFile(bundlePath);
            if (trigger != null) {
                unique.add(trigger);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(unique));
    }

    /**
     * Resolves the {@code .reload} trigger file path associated with a bundle directory or manifest
     * file.
     *
     * @param bundlePath bundle directory or manifest file path
     * @return the normalized trigger file path
     */
    public static Path resolveTriggerFile(Path bundlePath) {
        Objects.requireNonNull(bundlePath, "bundlePath must not be null");
        Path normalized = bundlePath.toAbsolutePath().normalize();
        Path fileName = normalized.getFileName();
        boolean isManifestFile = Files.isRegularFile(normalized);
        if (!isManifestFile && fileName != null) {
            String lowerName = fileName.toString().toLowerCase(Locale.ROOT);
            if (lowerName.endsWith(".toml")) {
                isManifestFile = true;
            }
        }
        if (isManifestFile) {
            Path parent = normalized.getParent();
            if (parent != null) {
                return parent.resolve(RELOAD_TRIGGER_FILENAME).normalize();
            }
        }
        return normalized.resolve(RELOAD_TRIGGER_FILENAME).normalize();
    }

    /**
     * Writes an updated timestamp marker to the given reload trigger file and advances its
     * modification time monotonically so coarse-grained filesystems always observe a change.
     *
     * @param triggerFile path to the trigger file (typically {@code .reload})
     * @return the updated {@code triggerFile} path
     * @throws IOException if creating parent directories, writing content, or updating timestamps fails
     */
    public static Path touchTriggerFile(Path triggerFile) throws IOException {
        Objects.requireNonNull(triggerFile, "triggerFile must not be null");
        Path parent = triggerFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        long previousMillis = 0L;
        if (Files.exists(triggerFile)) {
            previousMillis = Files.getLastModifiedTime(triggerFile).toMillis();
        }
        byte[] payload = (Instant.now().toString() + "\n").getBytes(StandardCharsets.UTF_8);
        Files.write(
                triggerFile,
                payload,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
        long nextMillis = Math.max(System.currentTimeMillis(), previousMillis + 1L);
        Files.setLastModifiedTime(triggerFile, FileTime.fromMillis(nextMillis));
        return triggerFile;
    }

    /** Returns the unmodifiable list of resolved trigger files watched by this instance. */
    public List<Path> getTriggerFiles() {
        return triggerFiles;
    }

    void captureBaseline() {
        synchronized (lifecycleLock) {
            baselineSnapshots.clear();
            for (Path triggerFile : triggerFiles) {
                baselineSnapshots.put(triggerFile, TriggerSnapshot.capture(triggerFile));
            }
        }
    }

    /** Captures a fresh baseline snapshot and starts background polling. Safe to call repeatedly. */
    public void start() {
        synchronized (lifecycleLock) {
            if (running.get()) {
                return;
            }
            captureBaseline();
            ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable runnable) {
                    Thread thread = new Thread(runnable, "byterules-reload-trigger-watcher");
                    thread.setDaemon(true);
                    return thread;
                }
            });
            this.executor = scheduler;
            running.set(true);
            scheduler.scheduleWithFixedDelay(new Runnable() {
                @Override
                public void run() {
                    if (!running.get()) {
                        return;
                    }
                    pollOnce();
                }
            }, pollMillis, pollMillis, TimeUnit.MILLISECONDS);
        }
    }

    void pollOnce() {
        boolean shouldReload = false;
        synchronized (lifecycleLock) {
            for (Path triggerFile : triggerFiles) {
                TriggerSnapshot previous = baselineSnapshots.get(triggerFile);
                if (previous == null) {
                    previous = TriggerSnapshot.ABSENT;
                }
                TriggerSnapshot current = TriggerSnapshot.capture(triggerFile);
                baselineSnapshots.put(triggerFile, current);
                if (!previous.exists && current.exists) {
                    shouldReload = true;
                } else if (previous.exists && current.exists && !previous.sameFileState(current)) {
                    shouldReload = true;
                }
            }
        }
        if (shouldReload) {
            try {
                onReload.run();
            } catch (Throwable ex) {
                if (ex instanceof VirtualMachineError) {
                    throw (VirtualMachineError) ex;
                }
                LOGGER.log(Level.SEVERE, "ByteRules trigger-file reload callback failed", ex);
            }
        }
    }

    /** Stops background polling and awaits termination of the scheduler thread. */
    public void stop() {
        ScheduledExecutorService schedulerToStop;
        synchronized (lifecycleLock) {
            if (!running.getAndSet(false)) {
                return;
            }
            schedulerToStop = this.executor;
            this.executor = null;
        }
        if (schedulerToStop != null) {
            schedulerToStop.shutdownNow();
            try {
                schedulerToStop.awaitTermination(SHUTDOWN_AWAIT_MILLIS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** {@inheritDoc} */
    @Override
    public void close() {
        stop();
    }

    /** Returns {@code true} if the watcher is currently polling. */
    public boolean isRunning() {
        return running.get();
    }

    private static final class TriggerSnapshot {

        private static final TriggerSnapshot ABSENT = new TriggerSnapshot(false, 0L, 0L, null);

        private final boolean exists;
        private final long lastModifiedNanos;
        private final long size;
        private final Object fileKey;

        private TriggerSnapshot(boolean exists, long lastModifiedNanos, long size, Object fileKey) {
            this.exists = exists;
            this.lastModifiedNanos = lastModifiedNanos;
            this.size = size;
            this.fileKey = fileKey;
        }

        private static TriggerSnapshot capture(Path triggerFile) {
            try {
                BasicFileAttributes attrs = Files.readAttributes(triggerFile, BasicFileAttributes.class);
                long mtimeNanos = attrs.lastModifiedTime().to(TimeUnit.NANOSECONDS);
                return new TriggerSnapshot(true, mtimeNanos, attrs.size(), attrs.fileKey());
            } catch (NoSuchFileException ex) {
                return ABSENT;
            } catch (IOException ex) {
                return ABSENT;
            }
        }

        private boolean sameFileState(TriggerSnapshot other) {
            return this.lastModifiedNanos == other.lastModifiedNanos
                    && this.size == other.size
                    && Objects.equals(this.fileKey, other.fileKey);
        }
    }
}
