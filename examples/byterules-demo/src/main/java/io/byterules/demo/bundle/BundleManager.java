package io.byterules.demo.bundle;

import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlPosition;
import org.tomlj.TomlTable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Manages listing, enabling/disabling, and triggering hot-reloads for rule bundles in the
 * ByteRules demo application.
 */
public final class BundleManager {

    /** Reload trigger filename monitored by the ByteRules agent. */
    public static final String RELOAD_TRIGGER_FILENAME = ".reload";

    private static final Pattern ENABLED_LINE_PATTERN =
            Pattern.compile("^(\\s*enabled\\s*=\\s*)(true|false)(\\s*(?:#.*)?)$");

    private final Path bundlesDir;

    /** Creates a manager rooted at {@code bundlesDir}. */
    public BundleManager(Path bundlesDir) {
        this.bundlesDir = Objects.requireNonNull(bundlesDir, "bundlesDir must not be null")
                .toAbsolutePath()
                .normalize();
    }

    /** Lists all valid child bundle descriptors discovered under the configured bundles root. */
    public List<BundleDescriptor> listBundles() {
        if (!Files.isDirectory(bundlesDir)) {
            return Collections.emptyList();
        }
        List<Path> childDirs = new ArrayList<>();
        try (Stream<Path> stream = Files.list(bundlesDir)) {
            stream.filter(Files::isDirectory).forEach(childDirs::add);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to list bundles directory: " + bundlesDir, e);
        }
        childDirs.sort(Comparator.comparing(path -> path.getFileName().toString()));

        List<BundleDescriptor> descriptors = new ArrayList<>();
        for (Path dir : childDirs) {
            Path manifest = dir.resolve("bundle.toml");
            if (Files.isRegularFile(manifest)) {
                descriptors.add(parseDescriptor(dir.getFileName().toString(), manifest));
            }
        }
        return Collections.unmodifiableList(descriptors);
    }

    /** Toggles the {@code enabled} flag for the named bundle directory and touches {@code .reload}. */
    public synchronized BundleDescriptor toggleBundle(String directoryName) {
        Path manifest = resolveManifest(directoryName);
        BundleDescriptor current = parseDescriptor(directoryName, manifest);
        return setBundleEnabled(directoryName, !current.isEnabled());
    }

    /** Sets the {@code enabled} flag atomically in the bundle manifest and touches {@code .reload}. */
    public synchronized BundleDescriptor setBundleEnabled(String directoryName, boolean enabled) {
        Path manifest = resolveManifest(directoryName);
        try {
            List<String> lines = Files.readAllLines(manifest, StandardCharsets.UTF_8);
            List<String> updated = rewriteBundleEnabled(lines, enabled);
            writeAtomically(manifest, updated);
            BundleDescriptor descriptor = parseDescriptor(directoryName, manifest);
            touchReloadTrigger();
            return descriptor;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to update bundle manifest: " + manifest, e);
        }
    }

    private synchronized Path touchReloadTrigger() {
        Path triggerFile = bundlesDir.resolve(RELOAD_TRIGGER_FILENAME);
        try {
            if (!Files.isDirectory(bundlesDir)) {
                throw new IllegalStateException("Bundles directory does not exist: " + bundlesDir);
            }
            long previousMillis = 0L;
            if (Files.exists(triggerFile)) {
                previousMillis = Files.getLastModifiedTime(triggerFile).toMillis();
            }
            String payload = Instant.now().toString() + System.lineSeparator();
            Files.write(triggerFile, payload.getBytes(StandardCharsets.UTF_8));
            long nextMillis = Math.max(System.currentTimeMillis(), previousMillis + 1L);
            Files.setLastModifiedTime(triggerFile, FileTime.fromMillis(nextMillis));
            return triggerFile;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to touch reload trigger file: " + triggerFile, e);
        }
    }

    private static void writeAtomically(Path manifest, List<String> lines) throws IOException {
        Path parent = manifest.getParent();
        Path tempFile = Files.createTempFile(parent, ".bundle.toml.", ".tmp");
        boolean moved = false;
        try {
            Files.write(tempFile, lines, StandardCharsets.UTF_8);
            try {
                Files.move(tempFile, manifest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tempFile, manifest, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup of temp file.
                }
            }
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
            String defaultMode = getStringOrDefault(bundleTable, "default_mode", "SECURITY");

            Boolean enabledBoxed = bundleTable.getBoolean("enabled");
            boolean enabled = true;
            if (enabledBoxed != null) {
                enabled = enabledBoxed.booleanValue();
            }

            int ruleCount = 0;
            TomlArray rulesArray = result.getArray("rules");
            if (rulesArray != null) {
                ruleCount = rulesArray.size();
            }

            return new BundleDescriptor(
                    directoryName,
                    id,
                    name,
                    version,
                    description,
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
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                joined.append('\n');
            }
            joined.append(lines.get(i));
        }
        TomlParseResult result = Toml.parse(joined.toString());
        if (result.hasErrors()) {
            throw new IllegalStateException("Invalid TOML in bundle.toml: " + result.errors().get(0));
        }
        TomlTable bundleTable = result.getTable("bundle");
        TomlPosition bundlePos = result.inputPositionOf("bundle");
        if (bundleTable == null || bundlePos == null) {
            throw new IllegalStateException("Missing [bundle] section in bundle.toml");
        }

        TomlPosition enabledPos = bundleTable.inputPositionOf("enabled");
        String replacementValue = Boolean.toString(enabled);
        List<String> output = new ArrayList<>(lines.size() + 1);
        output.addAll(lines);

        if (enabledPos != null) {
            int idx = enabledPos.line() - 1;
            if (idx < 0 || idx >= output.size()) {
                throw new IllegalStateException(
                        "Resolved [bundle].enabled line out of bounds: " + enabledPos.line());
            }
            Matcher matcher = ENABLED_LINE_PATTERN.matcher(output.get(idx));
            if (matcher.matches()) {
                output.set(idx, matcher.group(1) + replacementValue + matcher.group(3));
            } else {
                output.set(idx, "enabled = " + replacementValue);
            }
        } else {
            int insertIdx = Math.min(bundlePos.line(), output.size());
            output.add(insertIdx, "enabled = " + replacementValue);
        }
        return output;
    }
}
