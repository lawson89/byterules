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
        Set<Path> seenCandidates = new LinkedHashSet<>();

        for (Path root : normalizedRoots) {
            if (!Files.exists(root)) {
                entries.add(BundleEntry.error(root, "Bundle path does not exist: " + root));
                continue;
            }
            if (Files.isRegularFile(root)) {
                if (seenCandidates.add(root)) {
                    entries.add(inspectSingleBundle(root, root, testModeEnabled));
                }
            } else if (Files.isDirectory(root)) {
                Path directManifest = root.resolve(BundleLoader.MANIFEST_FILE_NAME);
                if (Files.isRegularFile(directManifest)) {
                    if (seenCandidates.add(root)) {
                        entries.add(inspectSingleBundle(root, directManifest, testModeEnabled));
                    }
                } else {
                    List<Path> children;
                    try {
                        children = BundleLoader.discoverChildBundleDirectories(root);
                    } catch (RuleConfigException ignored) {
                        children = Collections.emptyList();
                    }
                    for (Path child : children) {
                        if (seenCandidates.add(child)) {
                            entries.add(inspectSingleBundle(
                                    child,
                                    child.resolve(BundleLoader.MANIFEST_FILE_NAME),
                                    testModeEnabled));
                        }
                    }
                }
            } else {
                entries.add(BundleEntry.error(root, "Bundle path is neither a file nor a directory: " + root));
            }
        }

        boolean overallValid;
        int enabledBundleCount = 0;
        int totalCompiledRules = 0;
        String overallError = null;
        try {
            BundleSet bundleSet = bundleLoader.loadBundles(normalizedRoots, testModeEnabled);
            if (bundleSet.isEmpty()) {
                throw new RuleConfigException(
                        "No rule bundles found in the specified path(s): " + normalizedRoots);
            }
            CompiledRuleSet compiled = ruleSetCompiler.compile(bundleSet, null, testModeEnabled);
            overallValid = true;
            enabledBundleCount = compiled.getBundleCount();
            totalCompiledRules = compiled.size();
        } catch (RuleConfigException | RuleCompilationException ex) {
            overallValid = false;
            overallError = ex.getMessage();
            for (BundleEntry entry : entries) {
                if (entry.isValid() && entry.getBundle() != null && entry.getBundle().getMetadata().isEnabled()) {
                    enabledBundleCount++;
                    totalCompiledRules += entry.getCompiledRuleCount();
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
