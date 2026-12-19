package io.byterules.agent.config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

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
            RuleAction defaultAction) {
        this(
                id,
                name,
                version,
                description,
                category,
                tags,
                author,
                date,
                license,
                url,
                repository,
                icon,
                iconPath,
                enabled,
                defaultMode,
                defaultAction,
                Collections.emptyList());
    }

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
        if (tags == null || tags.isEmpty()) {
            this.tags = Collections.emptyList();
        } else {
            List<String> copy = new ArrayList<>();
            for (String tag : tags) {
                if (tag != null && !tag.trim().isEmpty()) {
                    copy.add(tag.trim());
                }
            }
            this.tags = Collections.unmodifiableList(copy);
        }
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
        if (jexlAllow == null || jexlAllow.isEmpty()) {
            this.jexlAllow = Collections.emptyList();
        } else {
            List<String> copy = new ArrayList<>();
            for (String entry : jexlAllow) {
                if (entry != null && !entry.trim().isEmpty()) {
                    copy.add(entry.trim());
                }
            }
            this.jexlAllow = Collections.unmodifiableList(copy);
        }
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

    public String getAuthor() {
        return author;
    }

    public String getDate() {
        return date;
    }

    public String getLicense() {
        return license;
    }

    public String getUrl() {
        return url;
    }

    public String getRepository() {
        return repository;
    }

    public String getIcon() {
        return icon;
    }

    public Path getIconPath() {
        return iconPath;
    }

    public Optional<Path> findIconPath() {
        return Optional.ofNullable(iconPath);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public RuleMode getDefaultMode() {
        return defaultMode;
    }

    public RuleAction getDefaultAction() {
        return defaultAction;
    }

    public RuleAction getEffectiveDefaultAction() {
        if (defaultAction != null) {
            return defaultAction;
        }
        return RuleAction.AUDIT;
    }

    public List<String> getJexlAllow() {
        return jexlAllow;
    }
}