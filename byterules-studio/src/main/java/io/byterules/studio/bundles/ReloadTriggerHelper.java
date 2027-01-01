package io.byterules.studio.bundles;

import io.byterules.agent.watch.ReloadTriggerWatcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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

    /**
     * Touches the {@code .reload} trigger file associated with each path in {@code rootPaths}.
     *
     * @param rootPaths bundle directories or manifest files
     * @return summary of touched files and any per-root errors
     */
    public static TriggerReloadResult touchReloadTriggers(List<Path> rootPaths) {
        List<Path> triggerFiles = ReloadTriggerWatcher.resolveTriggerFiles(rootPaths);
        if (triggerFiles.isEmpty()) {
            return new TriggerReloadResult(Collections.<Path>emptyList(), Collections.<String>emptyList());
        }

        List<Path> touched = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        for (Path triggerFile : triggerFiles) {
            Path parent = triggerFile.getParent();
            if (parent == null || !Files.isDirectory(parent)) {
                errors.add("Bundle root directory does not exist: " + displayParent(triggerFile, parent));
                continue;
            }
            try {
                ReloadTriggerWatcher.touchTriggerFile(triggerFile);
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

    /** Aggregate outcome of touching {@code .reload} trigger files across one or more roots. */
    public static final class TriggerReloadResult {

        private final List<Path> touchedFiles;
        private final List<String> errors;

        /**
         * Creates a trigger reload result.
         *
         * @param touchedFiles trigger files successfully updated
         * @param errors human-readable errors for roots that failed
         */
        public TriggerReloadResult(List<Path> touchedFiles, List<String> errors) {
            this.touchedFiles = Collections.unmodifiableList(new ArrayList<>(touchedFiles));
            this.errors = Collections.unmodifiableList(new ArrayList<>(errors));
        }

        /** Returns the unmodifiable list of trigger files successfully updated. */
        public List<Path> getTouchedFiles() {
            return touchedFiles;
        }

        /** Returns the unmodifiable list of errors encountered. */
        public List<String> getErrors() {
            return errors;
        }

        /** Returns {@code true} if at least one file was touched with no errors. */
        public boolean isSuccess() {
            return errors.isEmpty() && !touchedFiles.isEmpty();
        }

        /** Returns {@code true} if no files were touched and no errors occurred. */
        public boolean isEmpty() {
            return touchedFiles.isEmpty() && errors.isEmpty();
        }
    }
}
