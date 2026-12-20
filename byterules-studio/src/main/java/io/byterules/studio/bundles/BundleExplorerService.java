package io.byterules.studio.bundles;

import io.byterules.agent.cli.BundleValidator;
import io.byterules.agent.compiler.RuleCompilationException;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.config.BundleLoader;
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
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Headless-safe service for discovering, loading, and validating ByteRules bundles.
 */
public final class BundleExplorerService {

    private final BundleLoader bundleLoader;
    private final BundleValidator bundleValidator;

    public BundleExplorerService() {
        this(new BundleLoader(), new RuleSetCompiler());
    }

    public BundleExplorerService(BundleLoader bundleLoader, RuleSetCompiler ruleSetCompiler) {
        this.bundleLoader = Objects.requireNonNull(bundleLoader, "bundleLoader must not be null");
        Objects.requireNonNull(ruleSetCompiler, "ruleSetCompiler must not be null");
        this.bundleValidator = new BundleValidator(bundleLoader, ruleSetCompiler);
    }

    public BundleExplorerService(BundleLoader bundleLoader, BundleValidator bundleValidator) {
        this.bundleLoader = Objects.requireNonNull(bundleLoader, "bundleLoader must not be null");
        this.bundleValidator = Objects.requireNonNull(bundleValidator, "bundleValidator must not be null");
    }

    public BundleWorkspaceSnapshot loadAndValidate(List<Path> rootPaths, boolean testModeEnabled) {
        if (rootPaths == null || rootPaths.isEmpty()) {
            return new BundleWorkspaceSnapshot(
                    Collections.<Path>emptyList(),
                    testModeEnabled,
                    Collections.<BundleEntry>emptyList(),
                    true,
                    0,
                    0,
                    null);
        }

        List<Path> normalizedRoots = new ArrayList<>();
        for (Path root : rootPaths) {
            if (root != null) {
                normalizedRoots.add(root.toAbsolutePath().normalize());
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
                entries.add(new BundleEntry(
                        root,
                        null,
                        null,
                        false,
                        0,
                        "Bundle path does not exist: " + root,
                        ""));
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
                    List<Path> children = discoverChildBundles(root);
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
                entries.add(new BundleEntry(
                        root,
                        null,
                        null,
                        false,
                        0,
                        "Bundle path is neither a file nor a directory: " + root,
                        ""));
            }
        }

        boolean overallValid;
        int enabledBundleCount = 0;
        int totalCompiledRules = 0;
        String overallError = null;
        try {
            BundleValidator.ValidationResult aggregate =
                    bundleValidator.validate(normalizedRoots, testModeEnabled);
            overallValid = true;
            enabledBundleCount = aggregate.getEnabledBundleCount();
            totalCompiledRules = aggregate.getTotalCompiledRules();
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
            BundleValidator.ValidationResult result = bundleValidator.validate(
                    Collections.singletonList(targetPath),
                    testModeEnabled);
            return new BundleEntry(
                    targetPath,
                    loadedBundle.getManifestFile(),
                    loadedBundle,
                    true,
                    result.getTotalCompiledRules(),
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

    private static List<Path> discoverChildBundles(Path parentDir) {
        List<Path> childBundles = new ArrayList<>();
        try (Stream<Path> stream = Files.list(parentDir)) {
            stream.filter(Files::isDirectory)
                    .filter(dir -> Files.isRegularFile(dir.resolve(BundleLoader.MANIFEST_FILE_NAME)))
                    .sorted(Comparator.comparing(dir -> dir.getFileName().toString()))
                    .forEach(childBundles::add);
        } catch (IOException ignored) {
            return Collections.emptyList();
        }
        return childBundles;
    }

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
