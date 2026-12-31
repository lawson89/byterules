package io.byterules.studio.bundles;

import io.byterules.agent.watch.ReloadTriggerWatcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Helper that touches {@code .reload} trigger files in configured bundle roots
 * so running ByteRules agents using {@code reload=watch} pick up edits atomically.
 */
public final class ReloadTriggerHelper {

    private ReloadTriggerHelper() {
    }

    public static TriggerReloadResult touchReloadTriggers(List<Path> rootPaths) {
        List<Path> triggerFiles = ReloadTriggerWatcher.resolveTriggerFiles(rootPaths);
        if (triggerFiles.isEmpty()) {
            return new TriggerReloadResult(Collections.<Path>emptyList(), Collections.<String>emptyList());
        }

        List<Path> touched = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        String payload = Instant.now().toString() + System.lineSeparator();
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);

        for (Path triggerFile : triggerFiles) {
            Path parent = triggerFile.getParent();
            if (parent == null || !Files.isDirectory(parent)) {
                errors.add("Bundle root directory does not exist: " + displayParent(triggerFile, parent));
                continue;
            }
            try {
                long previousMillis = 0L;
                if (Files.exists(triggerFile)) {
                    previousMillis = Files.getLastModifiedTime(triggerFile).toMillis();
                }
                Files.write(triggerFile, payloadBytes);
                long nextMillis = Math.max(System.currentTimeMillis(), previousMillis + 1L);
                Files.setLastModifiedTime(triggerFile, FileTime.fromMillis(nextMillis));
                touched.add(triggerFile);
            } catch (IOException ex) {
                errors.add("Failed to touch " + triggerFile + ": " + ex.getMessage());
            }
        }
        return new TriggerReloadResult(touched, errors);
    }

    private static String displayParent(Path triggerFile, Path parent) {
        if (parent != null) {
            return parent.toString();
        }
        return triggerFile.toString();
    }

    public static final class TriggerReloadResult {

        private final List<Path> touchedFiles;
        private final List<String> errors;

        public TriggerReloadResult(List<Path> touchedFiles, List<String> errors) {
            this.touchedFiles = Collections.unmodifiableList(new ArrayList<>(touchedFiles));
            this.errors = Collections.unmodifiableList(new ArrayList<>(errors));
        }

        public List<Path> getTouchedFiles() {
            return touchedFiles;
        }

        public List<String> getErrors() {
            return errors;
        }

        public boolean isSuccess() {
            return errors.isEmpty() && !touchedFiles.isEmpty();
        }

        public boolean isEmpty() {
            return touchedFiles.isEmpty() && errors.isEmpty();
        }
    }
}
