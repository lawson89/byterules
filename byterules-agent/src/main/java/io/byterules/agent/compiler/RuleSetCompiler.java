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

public final class RuleSetCompiler {

    private final BundleLoader bundleLoader;
    private final JavaFileRuleCompiler javaCompiler;
    private final JexlEngine jexlEngine;

    public RuleSetCompiler() {
        this(new BundleLoader(), new JavaFileRuleCompiler(), JexlEngineFactory.createDefaultEngine());
    }

    public RuleSetCompiler(
            BundleLoader bundleLoader,
            JavaFileRuleCompiler javaCompiler,
            JexlEngine jexlEngine) {
        this.bundleLoader = Objects.requireNonNull(bundleLoader, "bundleLoader must not be null");
        this.javaCompiler = Objects.requireNonNull(javaCompiler, "javaCompiler must not be null");
        this.jexlEngine = Objects.requireNonNull(jexlEngine, "jexlEngine must not be null");
    }

    public CompiledRuleSet compile(Path bundlePath) {
        return compile(bundlePath, null, BundleLoader.isTestModeEnabled());
    }

    public CompiledRuleSet compile(Path bundlePath, ClassLoader parentClassLoader) {
        return compile(bundlePath, parentClassLoader, BundleLoader.isTestModeEnabled());
    }

    public CompiledRuleSet compile(Path bundlePath, ClassLoader parentClassLoader, boolean testModeEnabled) {
        if (bundlePath == null) {
            throw new RuleCompilationException("bundlePath must not be null");
        }
        return compile(Collections.singletonList(bundlePath), parentClassLoader, testModeEnabled);
    }

    public CompiledRuleSet compile(List<Path> bundlePaths) {
        return compile(bundlePaths, null, BundleLoader.isTestModeEnabled());
    }

    public CompiledRuleSet compile(List<Path> bundlePaths, ClassLoader parentClassLoader) {
        return compile(bundlePaths, parentClassLoader, BundleLoader.isTestModeEnabled());
    }

    public CompiledRuleSet compile(List<Path> bundlePaths, ClassLoader parentClassLoader, boolean testModeEnabled) {
        BundleSet bundleSet = bundleLoader.loadBundles(bundlePaths, testModeEnabled);
        return compile(bundleSet, parentClassLoader, testModeEnabled);
    }

    public CompiledRuleSet compile(BundleSet bundleSet, ClassLoader parentClassLoader) {
        if (bundleSet == null) {
            throw new RuleCompilationException("BundleSet must not be null");
        }
        return compile(bundleSet, parentClassLoader, bundleSet.isTestModeEnabled());
    }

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
                    handler = compileJexlRule(rule, bundleJexlEngine);
                }
                compiledRules.add(new CompiledRule(metadata, rule, handler));
            }
        }

        RuleRegistry registry = MatchingRuleRegistry.fromCompiledRules(compiledRules);
        return new CompiledRuleSet(activeBundles, compiledRules, registry);
    }

    private RuleHandler compileJexlRule(RuleDefinition rule, JexlEngine engine) {
        HandlerSourceType type = rule.getHandlerSource().getType();
        if (type == HandlerSourceType.JEXL_EXPR || type == HandlerSourceType.JEXL_SCRIPT) {
            return JexlRuleHandler.compile(rule, engine);
        }
        throw new RuleCompilationException(
                "Unsupported handler source type '" + type + "' for rule '" + rule.getQualifiedId() + "'");
    }
}