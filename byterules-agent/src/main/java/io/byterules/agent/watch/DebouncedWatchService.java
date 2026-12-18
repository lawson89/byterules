package io.byterules.agent.watch;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DebouncedWatchService implements AutoCloseable {

    public static final long DEFAULT_DEBOUNCE_MS = 150L;

    private static final Logger LOGGER = Logger.getLogger(DebouncedWatchService.class.getName());

    private final Path rulesFile;
    private final String rulesFileName;
    private final long debounceMillis;
    private final Runnable onReload;
    private final Object lifecycleLock = new Object();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Set<Path> registeredDirectories = ConcurrentHashMap.newKeySet();
    private final Map<WatchKey, Path> keyToDirectory = new ConcurrentHashMap<>();

    private volatile WatchService watchService;
    private Thread watchThread;
    private ScheduledExecutorService debounceExecutor;
    private ScheduledFuture<?> pendingReload;

    public DebouncedWatchService(Path rulesFile, Runnable onReload) {
        this(rulesFile, DEFAULT_DEBOUNCE_MS, onReload);
    }

    public DebouncedWatchService(Path rulesFile, long debounceMillis, Runnable onReload) {
        this.rulesFile = Objects.requireNonNull(rulesFile, "rulesFile must not be null").toAbsolutePath().normalize();
        Path fileNamePath = this.rulesFile.getFileName();
        if (fileNamePath == null) {
            throw new IllegalArgumentException("rulesFile must have a file name: " + this.rulesFile);
        }
        this.rulesFileName = fileNamePath.toString();
        if (debounceMillis <= 0L) {
            this.debounceMillis = DEFAULT_DEBOUNCE_MS;
        } else {
            this.debounceMillis = debounceMillis;
        }
        this.onReload = Objects.requireNonNull(onReload, "onReload must not be null");
    }

    public void start() throws IOException {
        start(Collections.emptySet());
    }

    public void start(Collection<Path> additionalDirectories) throws IOException {
        synchronized (lifecycleLock) {
            if (running.get()) {
                updateWatchedDirectories(additionalDirectories);
                return;
            }
            this.watchService = FileSystems.getDefault().newWatchService();
            this.debounceExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "byterules-watch-debounce");
                t.setDaemon(true);
                return t;
            });

            registerDefaultDirectories();
            if (additionalDirectories != null) {
                for (Path dir : additionalDirectories) {
                    registerDirectoryIfPresent(dir);
                }
            }

            running.set(true);
            this.watchThread = new Thread(this::runWatchLoop, "byterules-watch-loop");
            this.watchThread.setDaemon(true);
            this.watchThread.start();
        }
    }

    public void updateWatchedDirectories(Collection<Path> directories) {
        synchronized (lifecycleLock) {
            if (!running.get() || watchService == null) {
                return;
            }
            registerDefaultDirectories();
            if (directories != null) {
                for (Path dir : directories) {
                    registerDirectoryIfPresent(dir);
                }
            }
        }
    }

    public void stop() {
        synchronized (lifecycleLock) {
            if (!running.compareAndSet(true, false)) {
                return;
            }
            if (pendingReload != null) {
                pendingReload.cancel(false);
                pendingReload = null;
            }
            if (watchService != null) {
                try {
                    watchService.close();
                } catch (IOException ex) {
                    LOGGER.log(Level.FINE, "Error closing WatchService", ex);
                }
                watchService = null;
            }
            if (watchThread != null) {
                watchThread.interrupt();
                watchThread = null;
            }
            if (debounceExecutor != null) {
                debounceExecutor.shutdownNow();
                debounceExecutor = null;
            }
            registeredDirectories.clear();
            keyToDirectory.clear();
        }
    }

    @Override
    public void close() {
        stop();
    }

    public boolean isRunning() {
        return running.get();
    }

    public static List<Path> defaultWatchedDirectories(Path rulesFile) {
        if (rulesFile == null) {
            return Collections.emptyList();
        }
        Path parent = rulesFile.toAbsolutePath().normalize().getParent();
        if (parent == null) {
            return Collections.emptyList();
        }
        List<Path> dirs = new ArrayList<>(2);
        dirs.add(parent);
        Path handlersDir = parent.resolve("handlers");
        if (Files.isDirectory(handlersDir)) {
            dirs.add(handlersDir);
        }
        return Collections.unmodifiableList(dirs);
    }

    private void registerDefaultDirectories() {
        for (Path dir : defaultWatchedDirectories(rulesFile)) {
            registerDirectoryIfPresent(dir);
        }
    }

    private void registerDirectoryIfPresent(Path dir) {
        if (dir == null || watchService == null) {
            return;
        }
        Path normalized = dir.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized) || registeredDirectories.contains(normalized)) {
            return;
        }
        try {
            WatchKey key = normalized.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY,
                    StandardWatchEventKinds.ENTRY_DELETE);
            registeredDirectories.add(normalized);
            keyToDirectory.put(key, normalized);
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING, "Unable to watch directory " + normalized, ex);
        }
    }

    private void runWatchLoop() {
        while (running.get()) {
            WatchKey key;
            try {
                WatchService service = this.watchService;
                if (service == null) {
                    break;
                }
                key = service.take();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            } catch (ClosedWatchServiceException ex) {
                break;
            }

            Path watchedDir = keyToDirectory.get(key);
            boolean shouldTrigger = false;

            for (WatchEvent<?> event : key.pollEvents()) {
                WatchEvent.Kind<?> kind = event.kind();
                if (kind == StandardWatchEventKinds.OVERFLOW) {
                    shouldTrigger = true;
                    continue;
                }
                Object context = event.context();
                if (!(context instanceof Path)) {
                    continue;
                }
                Path changedNamePath = (Path) context;
                String fileName = changedNamePath.getFileName().toString();

                if (watchedDir != null && "handlers".equals(fileName) && kind == StandardWatchEventKinds.ENTRY_CREATE) {
                    Path candidateHandlers = watchedDir.resolve(changedNamePath);
                    if (Files.isDirectory(candidateHandlers)) {
                        registerDirectoryIfPresent(candidateHandlers);
                    }
                }

                if (isRelevantFileChange(fileName)) {
                    shouldTrigger = true;
                }
            }

            boolean valid = key.reset();
            if (!valid && watchedDir != null) {
                keyToDirectory.remove(key);
                registeredDirectories.remove(watchedDir);
            }

            if (shouldTrigger) {
                scheduleReload();
            }
        }
    }

    private boolean isRelevantFileChange(String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            return false;
        }
        if (isIgnoredTempFile(fileName)) {
            return false;
        }
        if (rulesFileName.equals(fileName)) {
            return true;
        }
        return fileName.endsWith(".java") || fileName.endsWith(".jexl");
    }

    private static boolean isIgnoredTempFile(String fileName) {
        if (fileName.endsWith(".swp")
                || fileName.endsWith(".swx")
                || fileName.endsWith(".tmp")
                || fileName.endsWith(".bak")
                || fileName.endsWith("~")
                || fileName.endsWith(".part")
                || fileName.endsWith(".crdownload")
                || fileName.startsWith(".#")
                || "4913".equals(fileName)) {
            return true;
        }
        return false;
    }

    private void scheduleReload() {
        synchronized (lifecycleLock) {
            if (!running.get() || debounceExecutor == null || debounceExecutor.isShutdown()) {
                return;
            }
            if (pendingReload != null) {
                pendingReload.cancel(false);
            }
            pendingReload = debounceExecutor.schedule(() -> {
                if (!running.get()) {
                    return;
                }
                try {
                    onReload.run();
                } catch (Throwable ex) {
                    LOGGER.log(Level.SEVERE, "Error during debounced rule reload", ex);
                }
            }, debounceMillis, TimeUnit.MILLISECONDS);
        }
    }
}
