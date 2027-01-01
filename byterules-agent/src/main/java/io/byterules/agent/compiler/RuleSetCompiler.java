package io.byterules.agent.compiler;

import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.BundleSet;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleRegistry;
import org.apache.commons.jexl3.JexlEngine;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Orchestrates bundle loading, per-bundle Janino compilation, JEXL rule compilation, and
 * {@link MatchingRuleRegistry} construction into an immutable {@link CompiledRuleSet}.
 */
public final class RuleSetCompiler {

    private final BundleLoader bundleLoader;
    private final JavaFileRuleCompiler javaCompiler;
    private final JexlEngine jexlEngine;

    /** Creates a compiler using default {@link BundleLoader}, Janino, and sandboxed JEXL instances. */
    public RuleSetCompiler() {
        this(new BundleLoader(), new JavaFileRuleCompiler(), JexlEngineFactory.createDefaultEngine());
    }

    /**
     * Creates a compiler with explicit loader, Java compiler, and JEXL engine dependencies.
     *
     * @param bundleLoader manifest loader
     * @param javaCompiler in-memory Java handler compiler
     * @param jexlEngine base sandboxed JEXL engine
     */
    public RuleSetCompiler(
            BundleLoader bundleLoader,
            JavaFileRuleCompiler javaCompiler,
            JexlEngine jexlEngine) {
        this.bundleLoader = Objects.requireNonNull(bundleLoader, "bundleLoader must not be null");
        this.javaCompiler = Objects.requireNonNull(javaCompiler, "javaCompiler must not be null");
        this.jexlEngine = Objects.requireNonNull(jexlEngine, "jexlEngine must not be null");
    }

    /**
     * Loads and compiles a single bundle directory or manifest file.
     *
     * @param bundlePath bundle directory or manifest file
     * @param parentClassLoader parent classloader for compiled Java handlers
     * @param testModeEnabled whether {@link RuleMode#TEST} rules should be compiled
     * @return the compiled rule set
     */
    public CompiledRuleSet compile(Path bundlePath, ClassLoader parentClassLoader, boolean testModeEnabled) {
        if (bundlePath == null) {
            throw new RuleCompilationException("bundlePath must not be null");
        }
        return compile(Collections.singletonList(bundlePath), parentClassLoader, testModeEnabled);
    }

    /**
     * Loads and compiles one or more bundle paths.
     *
     * @param bundlePaths bundle directories, manifests, or parent directories
     * @param parentClassLoader parent classloader for compiled Java handlers
     * @param testModeEnabled whether {@link RuleMode#TEST} rules should be compiled
     * @return the compiled rule set
     */
    public CompiledRuleSet compile(List<Path> bundlePaths, ClassLoader parentClassLoader, boolean testModeEnabled) {
        BundleSet bundleSet = bundleLoader.loadBundles(bundlePaths, testModeEnabled);
        return compile(bundleSet, parentClassLoader, testModeEnabled);
    }

    /**
     * Compiles an already loaded {@link BundleSet}.
     *
     * @param bundleSet loaded bundle set to compile
     * @param parentClassLoader parent classloader for compiled Java handlers
     * @param testModeEnabled whether {@link RuleMode#TEST} rules should be compiled
     * @return the compiled rule set
     */
    public CompiledRuleSet compile(BundleSet bundleSet, ClassLoader parentClassLoader, boolean testModeEnabled) {
        if (bundleSet == null) {
            throw new RuleCompilationException("BundleSet must not be null");
        }

        List<BundleMetadata> activeBundles = new ArrayList<>();
        List<CompiledRule> compiledRules = new ArrayList<>();

        for (RuleBundle bundle : bundleSet.getBundles()) {
            BundleMetadata metadata = bundle.getMetadata();
            if (!metadata.isEnabled()) {
                continue;
            }
            activeBundles.add(metadata);

            List<RuleDefinition> activeRules = new ArrayList<>();
            List<RuleDefinition> javaRules = new ArrayList<>();
            Set<Path> activeJavaPaths = new HashSet<>();
            Set<Path> excludedJavaPaths = new HashSet<>();
            for (RuleDefinition rule : bundle.getRules()) {
                boolean isJavaFile = rule.getHandlerSource().getType() == HandlerSourceType.JAVA_FILE;
                Path resolvedJavaPath = null;
                if (isJavaFile && rule.getHandlerSource().getResolvedPath() != null) {
                    resolvedJavaPath = rule.getHandlerSource().getResolvedPath().toAbsolutePath().normalize();
                }
                if (!rule.isEnabled() || (rule.getMode() == RuleMode.TEST && !testModeEnabled)) {
                    if (resolvedJavaPath != null) {
                        excludedJavaPaths.add(resolvedJavaPath);
                    }
                    continue;
                }
                activeRules.add(rule);
                if (isJavaFile) {
                    javaRules.add(rule);
                    if (resolvedJavaPath != null) {
                        activeJavaPaths.add(resolvedJavaPath);
                    }
                }
            }
            for (RuleDefinition skippedRule : bundle.getSkippedRules()) {
                if (skippedRule.getHandlerSource().getType() == HandlerSourceType.JAVA_FILE
                        && skippedRule.getHandlerSource().getResolvedPath() != null) {
                    excludedJavaPaths.add(
                            skippedRule.getHandlerSource().getResolvedPath().toAbsolutePath().normalize());
                }
            }
            excludedJavaPaths.removeAll(activeJavaPaths);

            Map<String, RuleHandler> compiledJavaHandlers = Collections.emptyMap();
            if (!javaRules.isEmpty()) {
                compiledJavaHandlers = javaCompiler.compileBundle(
                        bundle.getBaseDirectory(), javaRules, excludedJavaPaths, parentClassLoader);
            }

            JexlEngine bundleJexlEngine = null;
            for (RuleDefinition rule : activeRules) {
                RuleHandler handler;
                if (rule.getHandlerSource().getType() == HandlerSourceType.JAVA_FILE) {
                    handler = compiledJavaHandlers.get(rule.getQualifiedId());
                    if (handler == null) {
                        throw new RuleCompilationException(
                                "Missing compiled Java handler for rule '" + rule.getQualifiedId() + "'");
                    }
                } else {
                    if (bundleJexlEngine == null) {
                        List<String> jexlAllow = metadata.getJexlAllow();
                        if (jexlAllow.isEmpty()) {
                            bundleJexlEngine = this.jexlEngine;
                        } else {
                            try {
                                bundleJexlEngine = JexlEngineFactory.createEngine(jexlAllow);
                            } catch (RuntimeException e) {
                                throw new RuleCompilationException(
                                        "Failed to configure JEXL permissions for bundle '" + metadata.getId()
                                                + "': " + e.getMessage(),
                                        e);
                            }
                        }
                    }
                    handler = JexlRuleHandler.compile(rule, bundleJexlEngine, metadata.getJexlAllow());
                }
                compiledRules.add(new CompiledRule(metadata, rule, handler));
            }
        }

        RuleRegistry registry = MatchingRuleRegistry.fromCompiledRules(compiledRules);
        return new CompiledRuleSet(activeBundles, compiledRules, registry);
    }
}