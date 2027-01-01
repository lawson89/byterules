package io.byterules.agent.config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable parsed rule bundle combining manifest metadata, active rules, and rules skipped due to
 * disabled state or inactive test mode.
 */
public final class RuleBundle {

    private final Path baseDirectory;
    private final Path manifestFile;
    private final BundleMetadata metadata;
    private final List<RuleDefinition> rules;
    private final List<RuleDefinition> skippedRules;

    /**
     * Creates a parsed rule bundle.
     *
     * @param baseDirectory bundle base directory (may be {@code null} for in-memory manifests)
     * @param manifestFile path to the {@code bundle.toml} file (may be {@code null})
     * @param metadata parsed bundle metadata
     * @param rules active rules to compile
     * @param skippedRules rules skipped due to {@code enabled = false} or inactive test mode
     */
    public RuleBundle(
            Path baseDirectory,
            Path manifestFile,
            BundleMetadata metadata,
            List<RuleDefinition> rules,
            List<RuleDefinition> skippedRules) {
        this.baseDirectory = baseDirectory;
        this.manifestFile = manifestFile;
        this.metadata = Objects.requireNonNull(metadata, "metadata must not be null");
        if (rules == null || rules.isEmpty()) {
            this.rules = Collections.emptyList();
        } else {
            this.rules = Collections.unmodifiableList(new ArrayList<>(rules));
        }
        if (skippedRules == null || skippedRules.isEmpty()) {
            this.skippedRules = Collections.emptyList();
        } else {
            this.skippedRules = Collections.unmodifiableList(new ArrayList<>(skippedRules));
        }
    }

    /** Returns the bundle base directory, or {@code null} for in-memory manifests. */
    public Path getBaseDirectory() {
        return baseDirectory;
    }

    /** Returns the manifest file path, or {@code null} for in-memory manifests. */
    public Path getManifestFile() {
        return manifestFile;
    }

    /** Returns the bundle metadata. */
    public BundleMetadata getMetadata() {
        return metadata;
    }

    /** Returns the unmodifiable list of active rule definitions. */
    public List<RuleDefinition> getRules() {
        return rules;
    }

    /** Returns the unmodifiable list of skipped rule definitions. */
    public List<RuleDefinition> getSkippedRules() {
        return skippedRules;
    }
}