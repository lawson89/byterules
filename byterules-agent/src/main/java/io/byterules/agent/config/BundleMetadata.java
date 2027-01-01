package io.byterules.agent.config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable metadata parsed from the {@code [bundle]} section of a {@code bundle.toml} manifest.
 */
public final class BundleMetadata {

    private final String id;
    private final String name;
    private final String version;
    private final String description;
    private final String category;
    private final List<String> tags;
    private final String author;
    private final String date;
    private final String license;
    private final String url;
    private final String repository;
    private final String icon;
    private final Path iconPath;
    private final boolean enabled;
    private final RuleMode defaultMode;
    private final RuleAction defaultAction;
    private final List<String> jexlAllow;

    /**
     * Creates immutable bundle metadata with trimmed identifiers and defensive unmodifiable list copies.
     *
     * @param id unique bundle identifier
     * @param name human-readable bundle name
     * @param version bundle version string
     * @param description optional bundle description
     * @param category optional category label
     * @param tags optional list of tags
     * @param author optional author name
     * @param date optional release/creation date string
     * @param license optional license identifier
     * @param url optional documentation URL
     * @param repository optional source repository URL
     * @param icon optional relative icon path
     * @param iconPath resolved contained icon file path (may be {@code null})
     * @param enabled whether the bundle is enabled
     * @param defaultMode default {@link RuleMode} for rules omitting {@code mode}
     * @param defaultAction optional default {@link RuleAction} for rules omitting {@code action}
     * @param jexlAllow optional additional static class/prefix allowlist entries for JEXL rules
     */
    public BundleMetadata(
            String id,
            String name,
            String version,
            String description,
            String category,
            List<String> tags,
            String author,
            String date,
            String license,
            String url,
            String repository,
            String icon,
            Path iconPath,
            boolean enabled,
            RuleMode defaultMode,
            RuleAction defaultAction,
            List<String> jexlAllow) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Bundle id must not be blank");
        }
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Bundle name must not be blank");
        }
        if (version == null || version.trim().isEmpty()) {
            throw new IllegalArgumentException("Bundle version must not be blank");
        }
        this.id = id.trim();
        this.name = name.trim();
        this.version = version.trim();
        this.description = RuleFiles.normalizeNullable(description);
        this.category = RuleFiles.normalizeNullable(category);
        this.tags = copyTrimmedList(tags);
        this.author = RuleFiles.normalizeNullable(author);
        this.date = RuleFiles.normalizeNullable(date);
        this.license = RuleFiles.normalizeNullable(license);
        this.url = RuleFiles.normalizeNullable(url);
        this.repository = RuleFiles.normalizeNullable(repository);
        this.icon = RuleFiles.normalizeNullable(icon);
        this.iconPath = iconPath;
        this.enabled = enabled;
        this.defaultMode = Objects.requireNonNull(defaultMode, "defaultMode must not be null");
        this.defaultAction = defaultAction;
        this.jexlAllow = copyTrimmedList(jexlAllow);
    }

    private static List<String> copyTrimmedList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> copy = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                copy.add(value.trim());
            }
        }
        if (copy.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(copy);
    }

    /** Returns the unique bundle identifier. */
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

    /** Returns the optional bundle description, or {@code null}. */
    public String getDescription() {
        return description;
    }

    /** Returns the optional bundle category, or {@code null}. */
    public String getCategory() {
        return category;
    }

    /** Returns the unmodifiable list of bundle tags. */
    public List<String> getTags() {
        return tags;
    }

    /** Returns the optional bundle author, or {@code null}. */
    public String getAuthor() {
        return author;
    }

    /** Returns the optional bundle date string, or {@code null}. */
    public String getDate() {
        return date;
    }

    /** Returns the optional license identifier, or {@code null}. */
    public String getLicense() {
        return license;
    }

    /** Returns the optional documentation URL, or {@code null}. */
    public String getUrl() {
        return url;
    }

    /** Returns the optional repository URL, or {@code null}. */
    public String getRepository() {
        return repository;
    }

    /** Returns the optional relative icon path declared in the manifest, or {@code null}. */
    public String getIcon() {
        return icon;
    }

    /** Returns the resolved icon path if present. */
    public Optional<Path> findIconPath() {
        return Optional.ofNullable(iconPath);
    }

    /** Returns {@code true} if the bundle is enabled. */
    public boolean isEnabled() {
        return enabled;
    }

    /** Returns the default {@link RuleMode} for rules in this bundle. */
    public RuleMode getDefaultMode() {
        return defaultMode;
    }

    /** Returns the explicitly configured default {@link RuleAction}, or {@code null} if omitted. */
    public RuleAction getDefaultAction() {
        return defaultAction;
    }

    /** Returns {@link #getDefaultAction()} when set, otherwise {@link RuleAction#AUDIT}. */
    public RuleAction getEffectiveDefaultAction() {
        if (defaultAction != null) {
            return defaultAction;
        }
        return RuleAction.AUDIT;
    }

    /** Returns the unmodifiable list of extra JEXL static allowlist entries for this bundle. */
    public List<String> getJexlAllow() {
        return jexlAllow;
    }
}