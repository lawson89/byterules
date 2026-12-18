package io.byterules.bootstrap;

import java.beans.ConstructorProperties;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class BundleStatus {

    private final String id;
    private final String name;
    private final String version;
    private final String description;
    private final String category;
    private final List<String> tags;
    private final boolean enabled;
    private final int ruleCount;

    @ConstructorProperties({
        "id",
        "name",
        "version",
        "description",
        "category",
        "tags",
        "enabled",
        "ruleCount"
    })
    public BundleStatus(
            String id,
            String name,
            String version,
            String description,
            String category,
            List<String> tags,
            boolean enabled,
            int ruleCount) {
        this.id = requireNonBlank(id, "id");
        this.name = requireNonBlank(name, "name");
        this.version = requireNonBlank(version, "version");
        this.description = normalizeNullable(description);
        this.category = normalizeNullable(category);
        this.tags = copyTags(tags);
        this.enabled = enabled;
        if (ruleCount < 0) {
            throw new IllegalArgumentException("ruleCount must not be negative: " + ruleCount);
        }
        this.ruleCount = ruleCount;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return value.trim();
    }

    private static String normalizeNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed;
    }

    private static List<String> copyTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> copy = new ArrayList<>(tags.size());
        for (String tag : tags) {
            if (tag != null) {
                String trimmed = tag.trim();
                if (!trimmed.isEmpty()) {
                    copy.add(trimmed);
                }
            }
        }
        if (copy.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(copy);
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

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BundleStatus)) {
            return false;
        }
        BundleStatus that = (BundleStatus) o;
        return enabled == that.enabled
                && ruleCount == that.ruleCount
                && Objects.equals(id, that.id)
                && Objects.equals(name, that.name)
                && Objects.equals(version, that.version)
                && Objects.equals(description, that.description)
                && Objects.equals(category, that.category)
                && Objects.equals(tags, that.tags);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name, version, description, category, tags, enabled, ruleCount);
    }

    @Override
    public String toString() {
        return "BundleStatus{"
                + "id='" + id + "'"
                + ", name='" + name + "'"
                + ", version='" + version + "'"
                + ", enabled=" + enabled
                + ", ruleCount=" + ruleCount
                + '}';
    }
}
