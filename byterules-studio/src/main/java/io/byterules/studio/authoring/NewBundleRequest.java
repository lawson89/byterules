package io.byterules.studio.authoring;

import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleMode;

import java.nio.file.Path;

/**
 * Request payload for scaffolding a new ByteRules bundle directory.
 */
public final class NewBundleRequest {

    private final Path parentDirectory;
    private final String bundleId;
    private final String name;
    private final String version;
    private final String description;
    private final RuleMode defaultMode;
    private final RuleAction defaultAction;
    private final boolean includeStarterRule;
    private final StarterBundleIcon starterIcon;
    private final Path customIconPath;

    public NewBundleRequest(
            Path parentDirectory,
            String bundleId,
            String name,
            String version,
            String description,
            RuleMode defaultMode,
            RuleAction defaultAction,
            boolean includeStarterRule) {
        this(
                parentDirectory,
                bundleId,
                name,
                version,
                description,
                defaultMode,
                defaultAction,
                includeStarterRule,
                null,
                null);
    }

    public NewBundleRequest(
            Path parentDirectory,
            String bundleId,
            String name,
            String version,
            String description,
            RuleMode defaultMode,
            RuleAction defaultAction,
            boolean includeStarterRule,
            StarterBundleIcon starterIcon,
            Path customIconPath) {
        this.parentDirectory = parentDirectory;
        this.bundleId = bundleId;
        this.name = name;
        this.version = version;
        this.description = description;
        this.defaultMode = defaultMode;
        this.defaultAction = defaultAction;
        this.includeStarterRule = includeStarterRule;
        this.starterIcon = starterIcon;
        this.customIconPath = customIconPath;
    }

    public Path getParentDirectory() {
        return parentDirectory;
    }

    public String getBundleId() {
        return bundleId;
    }

    public String getName() {
        return name;
    }

    public String getVersion() {
        return version;
    }

    public String getDescription() {
        return description;
    }

    public RuleMode getDefaultMode() {
        return defaultMode;
    }

    public RuleAction getDefaultAction() {
        return defaultAction;
    }

    public boolean isIncludeStarterRule() {
        return includeStarterRule;
    }

    public StarterBundleIcon getStarterIcon() {
        return starterIcon;
    }

    public Path getCustomIconPath() {
        return customIconPath;
    }
}
