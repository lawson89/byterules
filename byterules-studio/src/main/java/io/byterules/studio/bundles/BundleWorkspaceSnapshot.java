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

    public List<Path> getRootPaths() {
        return rootPaths;
    }

    public boolean isTestModeEnabled() {
        return testModeEnabled;
    }

    public List<BundleEntry> getEntries() {
        return entries;
    }

    public boolean isOverallValid() {
        return overallValid;
    }

    public int getEnabledBundleCount() {
        return enabledBundleCount;
    }

    public int getTotalCompiledRules() {
        return totalCompiledRules;
    }

    public String getOverallErrorMessage() {
        return overallErrorMessage;
    }
}
