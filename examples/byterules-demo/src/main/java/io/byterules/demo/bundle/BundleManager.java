package io.byterules.demo.bundle;

import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlTable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class BundleManager {

    private static final Pattern ENABLED_LINE_PATTERN =
            Pattern.compile("^(\\s*enabled\\s*=\\s*)(true|false)(.*)$");

    private final Path bundlesDir;

    public BundleManager(Path bundlesDir) {
        this.bundlesDir = Objects.requireNonNull(bundlesDir, "bundlesDir must not be null")
                .toAbsolutePath()
                .normalize();
    }

    public Path getBundlesDir() {
        return bundlesDir;
    }

    public List<BundleDescriptor> listBundles() {
        if (!Files.isDirectory(bundlesDir)) {
            return Collections.emptyList();
        }
        List<Path> childDirs = new ArrayList<Path>();
        try (Stream<Path> stream = Files.list(bundlesDir)) {
            stream.filter(Files::isDirectory).forEach(childDirs::add);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to list bundles directory: " + bundlesDir, e);
        }
        childDirs.sort(Comparator.comparing(path -> path.getFileName().toString()));

        List<BundleDescriptor> descriptors = new ArrayList<BundleDescriptor>();
        for (Path dir : childDirs) {
            Path manifest = dir.resolve("bundle.toml");
            if (Files.isRegularFile(manifest)) {
                descriptors.add(parseDescriptor(dir.getFileName().toString(), manifest));
            }
        }
        return Collections.unmodifiableList(descriptors);
    }

    public BundleDescriptor toggleBundle(String directoryName) {
        Path manifest = resolveManifest(directoryName);
        BundleDescriptor current = parseDescriptor(directoryName, manifest);
        return setBundleEnabled(directoryName, !current.isEnabled());
    }

    public BundleDescriptor setBundleEnabled(String directoryName, boolean enabled) {
        Path manifest = resolveManifest(directoryName);
        try {
            List<String> lines = Files.readAllLines(manifest, StandardCharsets.UTF_8);
            List<String> updated = rewriteBundleEnabled(lines, enabled);
            Files.write(manifest, updated, StandardCharsets.UTF_8);
            return parseDescriptor(directoryName, manifest);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to update bundle manifest: " + manifest, e);
        }
    }

    private Path resolveManifest(String directoryName) {
        if (directoryName == null || directoryName.trim().isEmpty()) {
            throw new IllegalArgumentException("directoryName must not be blank");
        }
        if (directoryName.contains("/")
                || directoryName.contains("\\")
                || directoryName.contains("..")) {
            throw new IllegalArgumentException("Invalid bundle directory name: " + directoryName);
        }
        Path bundleDir = bundlesDir.resolve(directoryName).normalize();
        if (!bundleDir.getParent().equals(bundlesDir)) {
            throw new IllegalArgumentException("Invalid bundle directory path: " + directoryName);
        }
        Path manifest = bundleDir.resolve("bundle.toml");
        if (!Files.isRegularFile(manifest)) {
            throw new IllegalArgumentException("Bundle manifest not found: " + manifest);
        }
        return manifest;
    }

    private BundleDescriptor parseDescriptor(String directoryName, Path manifest) {
        try {
            TomlParseResult result = Toml.parse(manifest);
            if (result.hasErrors()) {
                throw new IllegalStateException("Invalid TOML in " + manifest + ": " + result.errors().get(0));
            }
            TomlTable bundleTable = result.getTable("bundle");
            if (bundleTable == null) {
                throw new IllegalStateException("Missing [bundle] table in " + manifest);
            }
            String id = getStringOrDefault(bundleTable, "id", directoryName);
            String name = getStringOrDefault(bundleTable, "name", id);
            String version = getStringOrDefault(bundleTable, "version", "0.0.0");
            String description = getStringOrDefault(bundleTable, "description", "");
            String category = getStringOrDefault(bundleTable, "category", "");
            String defaultMode = getStringOrDefault(bundleTable, "default_mode", "SECURITY");

            Boolean enabledBoxed = bundleTable.getBoolean("enabled");
            boolean enabled = true;
            if (enabledBoxed != null) {
                enabled = enabledBoxed.booleanValue();
            }

            List<String> tags = new ArrayList<String>();
            TomlArray tagsArray = bundleTable.getArray("tags");
            if (tagsArray != null) {
                for (int i = 0; i < tagsArray.size(); i++) {
                    Object item = tagsArray.get(i);
                    if (item != null) {
                        tags.add(item.toString());
                    }
                }
            }

            int ruleCount = 0;
            TomlArray rulesArray = result.getArray("rules");
            if (rulesArray != null) {
                ruleCount = rulesArray.size();
            }

            return new BundleDescriptor(
                    directoryName,
                    manifest,
                    id,
                    name,
                    version,
                    description,
                    category,
                    tags,
                    enabled,
                    ruleCount,
                    defaultMode);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read bundle manifest: " + manifest, e);
        }
    }

    private static String getStringOrDefault(TomlTable table, String key, String defaultValue) {
        String value = table.getString(key);
        if (value == null) {
            return defaultValue;
        }
        return value;
    }

    static List<String> rewriteBundleEnabled(List<String> lines, boolean enabled) {
        String replacementValue = Boolean.toString(enabled);
        List<String> output = new ArrayList<String>(lines.size() + 1);
        boolean inBundleSection = false;
        boolean seenBundleSection = false;
        boolean updatedExisting = false;

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("[")) {
                if (inBundleSection && !updatedExisting) {
                    output.add("enabled = " + replacementValue);
                    updatedExisting = true;
                }
                if ("[bundle]".equals(trimmed)) {
                    inBundleSection = true;
                    seenBundleSection = true;
                } else {
                    inBundleSection = false;
                }
                output.add(line);
                continue;
            }

            if (inBundleSection && !updatedExisting) {
                Matcher matcher = ENABLED_LINE_PATTERN.matcher(line);
                if (matcher.matches()) {
                    output.add(matcher.group(1) + replacementValue + matcher.group(3));
                    updatedExisting = true;
                    continue;
                }
            }
            output.add(line);
        }

        if (seenBundleSection && inBundleSection && !updatedExisting) {
            output.add("enabled = " + replacementValue);
        } else if (!seenBundleSection) {
            throw new IllegalStateException("Missing [bundle] section in bundle.toml");
        }
        return output;
    }
}
