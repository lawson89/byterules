package io.byterules.studio.bundles;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable snapshot of discovered bundles and aggregate validation results.
 */
public final class BundleWorkspaceSnapshot {

    private final List<Path> rootPaths;
    private final boolean testModeEnabled;
    private final List<BundleEntry> entries;
    private final boolean overallValid;
    private final int enabledBundleCount;
    private final int totalCompiledRules;
    private final String overallErrorMessage;

    /**
     * Creates an immutable workspace validation snapshot.
     *
     * @param rootPaths normalized root paths scanned
     * @param testModeEnabled whether test-mode rules were included
     * @param entries per-bundle validation entries
     * @param overallValid {@code true} if all enabled bundles loaded and compiled cleanly
     * @param enabledBundleCount count of enabled bundles
     * @param totalCompiledRules total count of compiled active rules
     * @param overallErrorMessage aggregate error message when invalid, or {@code null}
     */
    public BundleWorkspaceSnapshot(
            List<Path> rootPaths,
            boolean testModeEnabled,
            List<BundleEntry> entries,
            boolean overallValid,
            int enabledBundleCount,
            int totalCompiledRules,
            String overallErrorMessage) {
        if (rootPaths == null) {
            this.rootPaths = Collections.emptyList();
        } else {
            this.rootPaths = Collections.unmodifiableList(new ArrayList<>(rootPaths));
        }
        this.testModeEnabled = testModeEnabled;
        if (entries == null) {
            this.entries = Collections.emptyList();
        } else {
            this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        }
        this.overallValid = overallValid;
        this.enabledBundleCount = enabledBundleCount;
        this.totalCompiledRules = totalCompiledRules;
        this.overallErrorMessage = overallErrorMessage;
    }

    /** Returns the unmodifiable list of scanned root paths. */
    public List<Path> getRootPaths() {
        return rootPaths;
    }

    /** Returns {@code true} if test-mode rules were enabled during validation. */
    public boolean isTestModeEnabled() {
        return testModeEnabled;
    }

    /** Returns the unmodifiable list of discovered bundle entries. */
    public List<BundleEntry> getEntries() {
        return entries;
    }

    /** Returns {@code true} if overall workspace validation succeeded. */
    public boolean isOverallValid() {
        return overallValid;
    }

    /** Returns the number of enabled bundles discovered. */
    public int getEnabledBundleCount() {
        return enabledBundleCount;
    }

    /** Returns the total number of compiled active rules across all valid bundles. */
    public int getTotalCompiledRules() {
        return totalCompiledRules;
    }

    /** Returns the aggregate error message when invalid, or {@code null}. */
    public String getOverallErrorMessage() {
        return overallErrorMessage;
    }
}
