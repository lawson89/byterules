package io.byterules.agent.config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class RuleBundle {

    private final Path baseDirectory;
    private final Path manifestFile;
    private final BundleMetadata metadata;
    private final List<RuleDefinition> rules;
    private final List<RuleDefinition> skippedRules;

    public RuleBundle(
            Path baseDirectory,
            Path manifestFile,
            BundleMetadata metadata,
            List<RuleDefinition> rules) {
        this(baseDirectory, manifestFile, metadata, rules, Collections.emptyList());
    }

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

    public Path getBaseDirectory() {
        return baseDirectory;
    }

    public Path getManifestFile() {
        return manifestFile;
    }

    public BundleMetadata getMetadata() {
        return metadata;
    }

    public List<RuleDefinition> getRules() {
        return rules;
    }

    public List<RuleDefinition> getSkippedRules() {
        return skippedRules;
    }
}