package io.byterules.agent.watch;

import io.byterules.agent.config.BundleLoader;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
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
import java.util.stream.Stream;

public final class DebouncedWatchService implements AutoCloseable {

    public static final long DEFAULT_DEBOUNCE_MS = 150L;

    private static final Logger LOGGER = Logger.getLogger(DebouncedWatchService.class.getName());

    private final List<Path> bundlePaths;
    private final long debounceMillis;
    private final Runnable onReload;
    private final Object lifecycleLock = new Object();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Set<Path> registeredDirectories = ConcurrentHashMap.newKeySet();
    private final Set<Path> containerRootDirectories = ConcurrentHashMap.newKeySet();
    private final Map<WatchKey, Path> keyToDirectory = new ConcurrentHashMap<>();

    private volatile WatchService watchService;
    private Thread watchThread;
    private ScheduledExecutorService debounceExecutor;
    private ScheduledFuture<?> pendingReload;

    public DebouncedWatchService(Path bundlePath, Runnable onReload) {
        this(bundlePath, DEFAULT_DEBOUNCE_MS, onReload);
    }

    public DebouncedWatchService(Path bundlePath, long debounceMillis, Runnable onReload) {
        this(
                Collections.singletonList(Objects.requireNonNull(bundlePath, "bundlePath must not be null")),
                debounceMillis,
                onReload);
    }

    public DebouncedWatchService(List<Path> bundlePaths, Runnable onReload) {
        this(bundlePaths, DEFAULT_DEBOUNCE_MS, onReload);
    }

    public DebouncedWatchService(List<Path> bundlePaths, long debounceMillis, Runnable onReload) {
        if (bundlePaths == null || bundlePaths.isEmpty()) {
            throw new IllegalArgumentException("bundlePaths must not be null or empty");
        }
        List<Path> normalized = new ArrayList<>(bundlePaths.size());
        for (Path path : bundlePaths) {
            Objects.requireNonNull(path, "bundlePath element must not be null");
            normalized.add(path.toAbsolutePath().normalize());
        }
        this.bundlePaths = Collections.unmodifiableList(normalized);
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
            Set<Path> desiredDirs = new LinkedHashSet<>(defaultWatchedDirectories(bundlePaths));
            if (directories != null) {
                for (Path dir : directories) {
                    if (dir != null) {
                        desiredDirs.add(dir.toAbsolutePath().normalize());
                    }
                }
            }
            Iterator<Map.Entry<WatchKey, Path>> iterator = keyToDirectory.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<WatchKey, Path> entry = iterator.next();
                Path watchedPath = entry.getValue();
                if (!desiredDirs.contains(watchedPath)) {
                    entry.getKey().cancel();
                    registeredDirectories.remove(watchedPath);
                    iterator.remove();
                }
            }
            registerDefaultDirectories();
            for (Path dir : desiredDirs) {
                registerDirectoryIfPresent(dir);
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
            containerRootDirectories.clear();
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

    public static List<Path> defaultWatchedDirectories(Collection<Path> bundlePaths) {
        if (bundlePaths == null || bundlePaths.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Path> dirs = new LinkedHashSet<>();
        for (Path rawPath : bundlePaths) {
            if (rawPath == null) {
                continue;
            }
            Path normalized = rawPath.toAbsolutePath().normalize();
            if (Files.isRegularFile(normalized)) {
                Path parent = normalized.getParent();
                if (parent != null) {
                    addBundleDirectoryAndSubdirs(parent, dirs);
                }
            } else if (Files.isDirectory(normalized)) {
                if (Files.isRegularFile(normalized.resolve(BundleLoader.MANIFEST_FILE_NAME))) {
                    addBundleDirectoryAndSubdirs(normalized, dirs);
                } else {
                    dirs.add(normalized);
                    try (Stream<Path> entries = Files.list(normalized)) {
                        entries.filter(Files::isDirectory)
                                .filter(dir -> Files.isRegularFile(dir.resolve(BundleLoader.MANIFEST_FILE_NAME)))
                                .forEach(dir -> addBundleDirectoryAndSubdirs(dir, dirs));
                    } catch (IOException ex) {
                        LOGGER.log(Level.FINE, "Unable to list bundle root directory " + normalized, ex);
                    }
                }
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(dirs));
    }

    private static void addBundleDirectoryAndSubdirs(Path bundleDir, Set<Path> dirs) {
        dirs.add(bundleDir);
        addSubtreeDirectories(bundleDir.resolve("handlers"), dirs);
        addSubtreeDirectories(bundleDir.resolve("scripts"), dirs);
    }

    private static void addSubtreeDirectories(Path rootDir, Set<Path> dirs) {
        if (!Files.isDirectory(rootDir)) {
            return;
        }
        try {
            Files.walkFileTree(rootDir, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    Path fileName = dir.getFileName();
                    if (fileName != null && fileName.toString().startsWith(".")) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    dirs.add(dir.toAbsolutePath().normalize());
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Unable to walk directory subtree " + rootDir, ex);
        }
    }

    private void registerDefaultDirectories() {
        for (Path root : bundlePaths) {
            if (Files.isDirectory(root) && !Files.isRegularFile(root.resolve(BundleLoader.MANIFEST_FILE_NAME))) {
                containerRootDirectories.add(root);
            }
        }
        for (Path dir : defaultWatchedDirectories(bundlePaths)) {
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

                if (watchedDir != null) {
                    Path candidate = watchedDir.resolve(changedNamePath).toAbsolutePath().normalize();
                    if (kind == StandardWatchEventKinds.ENTRY_CREATE
                            && Files.isDirectory(candidate)
                            && !fileName.startsWith(".")) {
                        if (containerRootDirectories.contains(watchedDir)) {
                            registerDirectoryIfPresent(candidate);
                            Set<Path> subDirs = new LinkedHashSet<>();
                            addSubtreeDirectories(candidate.resolve("handlers"), subDirs);
                            addSubtreeDirectories(candidate.resolve("scripts"), subDirs);
                            for (Path subDir : subDirs) {
                                registerDirectoryIfPresent(subDir);
                            }
                            if (Files.isRegularFile(candidate.resolve(BundleLoader.MANIFEST_FILE_NAME))) {
                                shouldTrigger = true;
                            }
                        } else {
                            if (registerDirectoryTreeAndCheckRelevantFiles(candidate)) {
                                shouldTrigger = true;
                            }
                        }
                    } else if (kind == StandardWatchEventKinds.ENTRY_DELETE
                            && containerRootDirectories.contains(watchedDir)
                            && registeredDirectories.remove(candidate)) {
                        shouldTrigger = true;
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

    private boolean registerDirectoryTreeAndCheckRelevantFiles(Path rootDir) {
        final boolean[] foundRelevant = new boolean[]{false};
        try {
            Files.walkFileTree(rootDir, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    Path name = dir.getFileName();
                    if (name != null && name.toString().startsWith(".")) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    registerDirectoryIfPresent(dir);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    Path name = file.getFileName();
                    if (name != null && isRelevantFileChange(name.toString())) {
                        foundRelevant[0] = true;
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "Unable to inspect created directory " + rootDir, ex);
        }
        return foundRelevant[0];
    }

    private boolean isRelevantFileChange(String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            return false;
        }
        if (isIgnoredTempFile(fileName)) {
            return false;
        }
        if (BundleLoader.MANIFEST_FILE_NAME.equals(fileName)) {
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