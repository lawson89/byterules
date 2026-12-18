package io.byterules.demo.bundle;

import java.util.Objects;

public final class BundleDescriptor {

    private final String directoryName;
    private final String id;
    private final String name;
    private final String version;
    private final String description;
    private final boolean enabled;
    private final int ruleCount;
    private final String defaultMode;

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

    public String getDirectoryName() {
        return directoryName;
    }

    public String getId() {
        return id;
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

    public boolean isEnabled() {
        return enabled;
    }

    public int getRuleCount() {
        return ruleCount;
    }

    public String getDefaultMode() {
        return defaultMode;
    }
}
