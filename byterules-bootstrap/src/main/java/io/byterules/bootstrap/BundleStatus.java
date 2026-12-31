package io.byterules.bootstrap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable status snapshot describing a single loaded rule bundle.
 *
 * <p>Included in {@link AgentStatus#getBundles()} so host applications, dashboards, and tests can
 * inspect active bundle metadata without depending on agent internals.
 */
public final class BundleStatus {

    private final String id;
    private final String name;
    private final String version;
    private final String description;
    private final String category;
    private final List<String> tags;
    private final boolean enabled;
    private final int ruleCount;

    /**
     * Creates an immutable bundle status snapshot.
     *
     * <p>Invoked by the agent runtime (for example, {@code DynamicRuleManager}) when publishing
     * {@link AgentStatus} snapshots, or by unit tests. Trims and filters {@code null}/blank
     * entries from {@code tags} into an unmodifiable list.
     *
     * @param id the non-blank bundle identifier
     * @param name the non-blank bundle display name
     * @param version the non-blank bundle version string
     * @param description optional bundle description ({@code null}/blank normalizes to
     *     {@code null})
     * @param category optional bundle category ({@code null}/blank normalizes to {@code null})
     * @param tags optional list of tags ({@code null}/blank elements are ignored)
     * @param enabled whether the bundle is currently enabled
     * @param ruleCount number of compiled rules in this bundle (must be {@code >= 0})
     * @throws IllegalArgumentException if {@code id}, {@code name}, or {@code version} is
     *     {@code null}/blank, or if {@code ruleCount} is negative
     */
    public BundleStatus(
            String id,
            String name,
            String version,
            String description,
            String category,
            List<String> tags,
            boolean enabled,
            int ruleCount) {
        this.id = BootstrapStrings.requireNonBlank(id, "id");
        this.name = BootstrapStrings.requireNonBlank(name, "name");
        this.version = BootstrapStrings.requireNonBlank(version, "version");
        this.description = BootstrapStrings.normalizeNullable(description);
        this.category = BootstrapStrings.normalizeNullable(category);
        this.tags = copyTags(tags);
        this.enabled = enabled;
        this.ruleCount = BootstrapStrings.requireNonNegativeInt(ruleCount, "ruleCount");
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

    /**
     * Returns the bundle identifier.
     *
     * @return the non-blank bundle ID
     */
    public String getId() {
        return id;
    }

    /**
     * Returns the bundle display name.
     *
     * @return the non-blank bundle name
     */
    public String getName() {
        return name;
    }

    /**
     * Returns the bundle version string.
     *
     * @return the non-blank version string
     */
    public String getVersion() {
        return version;
    }

    /**
     * Returns the optional bundle description.
     *
     * @return the description, or {@code null} if unset
     */
    public String getDescription() {
        return description;
    }

    /**
     * Returns the optional bundle category.
     *
     * @return the category, or {@code null} if unset
     */
    public String getCategory() {
        return category;
    }

    /**
     * Returns an unmodifiable list of normalized (trimmed, non-blank) tags for this bundle.
     *
     * @return the tag list (never {@code null})
     */
    public List<String> getTags() {
        return tags;
    }

    /**
     * Reports whether this bundle is currently enabled.
     *
     * @return {@code true} if enabled; {@code false} otherwise
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Returns the number of compiled rules belonging to this bundle.
     *
     * @return the rule count ({@code >= 0})
     */
    public int getRuleCount() {
        return ruleCount;
    }

    /**
     * Compares this bundle snapshot to another object for value equality across all fields.
     *
     * @param o the object to compare with
     * @return {@code true} if {@code o} is a {@code BundleStatus} with equal field values
     */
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

    /**
     * Computes a hash code consistent with {@link #equals(Object)}.
     *
     * @return hash code over all bundle status fields
     */
    @Override
    public int hashCode() {
        return Objects.hash(id, name, version, description, category, tags, enabled, ruleCount);
    }

    /**
     * Returns a concise diagnostic summary of this bundle snapshot.
     *
     * @return a human-readable representation of the bundle status
     */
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
