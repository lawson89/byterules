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

    /**
     * Creates a bundle scaffolding request without an icon.
     *
     * @param parentDirectory directory under which the new bundle directory will be created
     * @param bundleId unique bundle identifier
     * @param name human-readable bundle name
     * @param version initial bundle version
     * @param description optional bundle description
     * @param defaultMode default {@link RuleMode}
     * @param defaultAction default {@link RuleAction}
     * @param includeStarterRule whether to include a starter rule
     */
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

    /**
     * Creates a bundle scaffolding request with an optional starter or custom icon.
     *
     * @param parentDirectory directory under which the new bundle directory will be created
     * @param bundleId unique bundle identifier
     * @param name human-readable bundle name
     * @param version initial bundle version
     * @param description optional bundle description
     * @param defaultMode default {@link RuleMode}
     * @param defaultAction default {@link RuleAction}
     * @param includeStarterRule whether to include a starter rule
     * @param starterIcon optional bundled starter icon
     * @param customIconPath optional custom icon file path
     */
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

    /** Returns the parent directory where the bundle directory will be created. */
    public Path getParentDirectory() {
        return parentDirectory;
    }

    /** Returns the unique bundle identifier. */
    public String getBundleId() {
        return bundleId;
    }

    /** Returns the human-readable bundle name. */
    public String getName() {
        return name;
    }

    /** Returns the bundle version string. */
    public String getVersion() {
        return version;
    }

    /** Returns the optional bundle description. */
    public String getDescription() {
        return description;
    }

    /** Returns the default {@link RuleMode}. */
    public RuleMode getDefaultMode() {
        return defaultMode;
    }

    /** Returns the default {@link RuleAction}. */
    public RuleAction getDefaultAction() {
        return defaultAction;
    }

    /** Returns {@code true} if a starter rule should be scaffolded. */
    public boolean isIncludeStarterRule() {
        return includeStarterRule;
    }

    /** Returns the selected starter icon, or {@code null}. */
    public StarterBundleIcon getStarterIcon() {
        return starterIcon;
    }

    /** Returns the custom icon file path, or {@code null}. */
    public Path getCustomIconPath() {
        return customIconPath;
    }
}
