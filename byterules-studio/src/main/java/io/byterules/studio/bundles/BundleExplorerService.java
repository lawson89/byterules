package io.byterules.studio.bundles;

import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.RuleCompilationException;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.BundleSet;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleConfigException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Headless-safe service for discovering, loading, and validating ByteRules bundles.
 */
public final class BundleExplorerService {

    private final BundleLoader bundleLoader;
    private final RuleSetCompiler ruleSetCompiler;

    /** Creates a service using default {@link BundleLoader} and {@link RuleSetCompiler} instances. */
    public BundleExplorerService() {
        this(new BundleLoader(), new RuleSetCompiler());
    }

    /**
     * Creates a service with explicit loader and compiler dependencies.
     *
     * @param bundleLoader bundle manifest loader
     * @param ruleSetCompiler rule set compiler
     */
    public BundleExplorerService(BundleLoader bundleLoader, RuleSetCompiler ruleSetCompiler) {
        this.bundleLoader = Objects.requireNonNull(bundleLoader, "bundleLoader must not be null");
        this.ruleSetCompiler = Objects.requireNonNull(ruleSetCompiler, "ruleSetCompiler must not be null");
    }

    /**
     * Discovers, parses, and compiles all bundles under {@code rootPaths} into an immutable snapshot.
     *
     * @param rootPaths bundle directories, manifests, or parent directories to scan
     * @param testModeEnabled whether {@link io.byterules.agent.config.RuleMode#TEST} rules are enabled
     * @return the aggregate validation snapshot
     */
    public BundleWorkspaceSnapshot loadAndValidate(List<Path> rootPaths, boolean testModeEnabled) {
        List<Path> normalizedRoots = new ArrayList<>();
        if (rootPaths != null) {
            for (Path root : rootPaths) {
                if (root != null) {
                    normalizedRoots.add(root.toAbsolutePath().normalize());
                }
            }
        }
        if (normalizedRoots.isEmpty()) {
            return new BundleWorkspaceSnapshot(
                    Collections.<Path>emptyList(),
                    testModeEnabled,
                    Collections.<BundleEntry>emptyList(),
                    true,
                    0,
                    0,
                    null);
        }

        List<BundleEntry> entries = new ArrayList<>();
        Set<Path> seenManifests = new LinkedHashSet<>();
        boolean anyEntryInvalid = false;
        String firstEntryError = null;

        for (Path root : normalizedRoots) {
            if (!Files.exists(root)) {
                BundleEntry errorEntry = BundleEntry.error(root, "Bundle path does not exist: " + root);
                entries.add(errorEntry);
                if (!anyEntryInvalid) {
                    anyEntryInvalid = true;
                    firstEntryError = errorEntry.getErrorMessage();
                }
                continue;
            }
            if (Files.isRegularFile(root)) {
                if (seenManifests.add(root)) {
                    BundleEntry entry = inspectSingleBundle(root, root, testModeEnabled);
                    entries.add(entry);
                    if (!entry.isValid() && !anyEntryInvalid) {
                        anyEntryInvalid = true;
                        firstEntryError = entry.getErrorMessage();
                    }
                }
            } else if (Files.isDirectory(root)) {
                Path directManifest = root.resolve(BundleLoader.MANIFEST_FILE_NAME).normalize();
                if (Files.isRegularFile(directManifest)) {
                    if (seenManifests.add(directManifest)) {
                        BundleEntry entry = inspectSingleBundle(root, directManifest, testModeEnabled);
                        entries.add(entry);
                        if (!entry.isValid() && !anyEntryInvalid) {
                            anyEntryInvalid = true;
                            firstEntryError = entry.getErrorMessage();
                        }
                    }
                } else {
                    List<Path> children;
                    try {
                        children = BundleLoader.discoverChildBundleDirectories(root);
                    } catch (RuleConfigException ex) {
                        BundleEntry errorEntry = BundleEntry.error(root, ex.getMessage());
                        entries.add(errorEntry);
                        if (!anyEntryInvalid) {
                            anyEntryInvalid = true;
                            firstEntryError = errorEntry.getErrorMessage();
                        }
                        children = Collections.emptyList();
                    }
                    for (Path child : children) {
                        Path childManifest = child.resolve(BundleLoader.MANIFEST_FILE_NAME).normalize();
                        if (seenManifests.add(childManifest)) {
                            BundleEntry entry = inspectSingleBundle(child, childManifest, testModeEnabled);
                            entries.add(entry);
                            if (!entry.isValid() && !anyEntryInvalid) {
                                anyEntryInvalid = true;
                                firstEntryError = entry.getErrorMessage();
                            }
                        }
                    }
                }
            } else {
                BundleEntry errorEntry = BundleEntry.error(
                        root, "Bundle path is neither a file nor a directory: " + root);
                entries.add(errorEntry);
                if (!anyEntryInvalid) {
                    anyEntryInvalid = true;
                    firstEntryError = errorEntry.getErrorMessage();
                }
            }
        }

        int enabledBundleCount = 0;
        int totalCompiledRules = 0;
        for (BundleEntry entry : entries) {
            if (entry.isValid() && entry.getBundle() != null && entry.getBundle().getMetadata().isEnabled()) {
                enabledBundleCount++;
                totalCompiledRules += entry.getCompiledRuleCount();
            }
        }

        boolean overallValid;
        String overallError = null;
        if (anyEntryInvalid) {
            overallValid = false;
            overallError = firstEntryError;
        } else if (entries.isEmpty()) {
            overallValid = false;
            overallError = "No rule bundles found in configured paths: " + normalizedRoots;
        } else {
            overallValid = true;
            Set<String> seenBundleIds = new HashSet<>();
            for (BundleEntry entry : entries) {
                RuleBundle bundle = entry.getBundle();
                if (bundle != null && bundle.getMetadata() != null) {
                    String bundleId = bundle.getMetadata().getId();
                    if (!seenBundleIds.add(bundleId)) {
                        overallValid = false;
                        overallError = "Duplicate bundle id '" + bundleId + "'";
                        break;
                    }
                }
            }
        }

        return new BundleWorkspaceSnapshot(
                normalizedRoots,
                testModeEnabled,
                entries,
                overallValid,
                enabledBundleCount,
                totalCompiledRules,
                overallError);
    }

    private BundleEntry inspectSingleBundle(Path targetPath, Path manifestPath, boolean testModeEnabled) {
        String manifestPreview = readFilePreview(manifestPath);
        RuleBundle loadedBundle = null;
        try {
            loadedBundle = bundleLoader.loadBundle(targetPath, testModeEnabled);
            CompiledRuleSet compiled = ruleSetCompiler.compile(
                    new BundleSet(Collections.singletonList(loadedBundle)),
                    null,
                    testModeEnabled);
            return new BundleEntry(
                    targetPath,
                    loadedBundle.getManifestFile(),
                    loadedBundle,
                    true,
                    compiled.size(),
                    null,
                    manifestPreview);
        } catch (RuleConfigException | RuleCompilationException ex) {
            return new BundleEntry(
                    targetPath,
                    manifestPath,
                    loadedBundle,
                    false,
                    0,
                    ex.getMessage(),
                    manifestPreview);
        }
    }

    /**
     * Returns the inline expression or file contents backing {@code source}.
     *
     * @param source handler source descriptor (may be {@code null})
     * @return source text preview, or an empty string if unavailable
     */
    public static String readSourcePreview(HandlerSource source) {
        if (source == null) {
            return "";
        }
        if (source.getType() == HandlerSourceType.JEXL_EXPR) {
            if (source.getRawValue() == null) {
                return "";
            }
            return source.getRawValue();
        }
        return readFilePreview(source.getResolvedPath());
    }

    /**
     * Reads a regular file as UTF-8 text for editor/inspector preview.
     *
     * @param path file path to read (may be {@code null})
     * @return file contents, an empty string if missing, or a readable error message on I/O failure
     */
    public static String readFilePreview(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return "";
        }
        try {
            byte[] bytes = Files.readAllBytes(path);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return "Unable to read file " + path + ": " + ex.getMessage();
        }
    }
}
