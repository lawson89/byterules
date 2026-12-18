package io.byterules.demo.bundle;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class BundleDescriptor {

    private final String directoryName;
    private final Path manifestPath;
    private final String id;
    private final String name;
    private final String version;
    private final String description;
    private final String category;
    private final List<String> tags;
    private final boolean enabled;
    private final int ruleCount;
    private final String defaultMode;

    public BundleDescriptor(
            String directoryName,
            Path manifestPath,
            String id,
            String name,
            String version,
            String description,
            String category,
            List<String> tags,
            boolean enabled,
            int ruleCount,
            String defaultMode) {
        this.directoryName = Objects.requireNonNull(directoryName, "directoryName must not be null");
        this.manifestPath = Objects.requireNonNull(manifestPath, "manifestPath must not be null");
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.name = Objects.requireNonNull(name, "name must not be null");
        this.version = Objects.requireNonNull(version, "version must not be null");
        if (description == null) {
            this.description = "";
        } else {
            this.description = description;
        }
        if (category == null) {
            this.category = "";
        } else {
            this.category = category;
        }
        if (tags == null) {
            this.tags = Collections.emptyList();
        } else {
            this.tags = Collections.unmodifiableList(new ArrayList<String>(tags));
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

    public Path getManifestPath() {
        return manifestPath;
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

    public String getCategory() {
        return category;
    }

    public List<String> getTags() {
        return tags;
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
