package io.byterules.demo.bundle;

import java.util.Objects;

/**
 * Immutable summary of a demo rule bundle manifest displayed on the ByteRules demo dashboard.
 */
public final class BundleDescriptor {

    private final String directoryName;
    private final String id;
    private final String name;
    private final String version;
    private final String description;
    private final boolean enabled;
    private final int ruleCount;
    private final String defaultMode;

    /**
     * Creates a bundle descriptor.
     *
     * @param directoryName subdirectory name inside the demo bundles root
     * @param id bundle ID from {@code bundle.toml}
     * @param name human-readable bundle name
     * @param version bundle version string
     * @param description optional bundle description
     * @param enabled whether the bundle is enabled
     * @param ruleCount total number of rule tables declared in the manifest
     * @param defaultMode default rule mode (defaults to {@code "SECURITY"} when {@code null})
     */
    public BundleDescriptor(
            String directoryName,
            String id,
            String name,
            String version,
            String description,
            boolean enabled,
            int ruleCount,
            String defaultMode) {
        this.directoryName = Objects.requireNonNull(directoryName, "directoryName must not be null");
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.name = Objects.requireNonNull(name, "name must not be null");
        this.version = Objects.requireNonNull(version, "version must not be null");
        if (description == null) {
            this.description = "";
        } else {
            this.description = description;
        }
        this.enabled = enabled;
        this.ruleCount = ruleCount;
        if (defaultMode == null) {
            this.defaultMode = "SECURITY";
        } else {
            this.defaultMode = defaultMode;
        }
    }

    /** Returns the bundle subdirectory name. */
    public String getDirectoryName() {
        return directoryName;
    }

    /** Returns the bundle identifier. */
    public String getId() {
        return id;
    }

    /** Returns the human-readable bundle name. */
    public String getName() {
        return name;
    }

    /** Returns the bundle version string. */
    public String getVersion() {
        return version;
    }

    /** Returns the bundle description. */
    public String getDescription() {
        return description;
    }

    /** Returns {@code true} if the bundle is enabled. */
    public boolean isEnabled() {
        return enabled;
    }

    /** Returns the number of rules declared in the bundle manifest. */
    public int getRuleCount() {
        return ruleCount;
    }

    /** Returns the default rule mode string. */
    public String getDefaultMode() {
        return defaultMode;
    }
}
