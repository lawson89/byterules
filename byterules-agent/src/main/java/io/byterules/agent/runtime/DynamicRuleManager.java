package io.byterules.agent.runtime;

import io.byterules.agent.compiler.CompiledRule;
import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleFiles;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.agent.watch.DebouncedWatchService;
import io.byterules.bootstrap.AgentStatus;
import io.byterules.bootstrap.BundleStatus;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.bootstrap.RuleRegistry;

import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DynamicRuleManager {

    private static final Logger LOGGER = Logger.getLogger(DynamicRuleManager.class.getName());

    private final RuleSetCompiler compiler;
    private final ByteBuddyInstrumentationEngine instrumentationEngine;
    private volatile List<Path> bundlePaths;
    private final boolean testModeEnabled;
    private final ClassLoader handlerParentClassLoader;
    private final Object lifecycleLock = new Object();

    private volatile CompiledRuleSet activeRuleSet;
    private boolean shutDown = false;

    public DynamicRuleManager(Instrumentation instrumentation, Path bundlePath) {
        this(
                instrumentation,
                Collections.singletonList(Objects.requireNonNull(bundlePath, "bundlePath must not be null")));
    }

    public DynamicRuleManager(Instrumentation instrumentation, List<Path> bundlePaths) {
        this(
                instrumentation,
                new RuleSetCompiler(),
                bundlePaths,
                BundleLoader.isTestModeEnabled(),
                DynamicRuleManager.class.getClassLoader());
    }

    public DynamicRuleManager(
            Instrumentation instrumentation,
            List<Path> bundlePaths,
            boolean testModeEnabled,
            ClassLoader handlerParentClassLoader) {
        this(instrumentation, new RuleSetCompiler(), bundlePaths, testModeEnabled, handlerParentClassLoader);
    }

    public DynamicRuleManager(
            Instrumentation instrumentation,
            RuleSetCompiler compiler,
            List<Path> bundlePaths,
            boolean testModeEnabled,
            ClassLoader handlerParentClassLoader) {
        this.instrumentationEngine = new ByteBuddyInstrumentationEngine(instrumentation);
        this.compiler = Objects.requireNonNull(compiler, "compiler must not be null");
        this.bundlePaths = RuleFiles.normalizeBundlePaths(bundlePaths);
        this.testModeEnabled = testModeEnabled;
        if (handlerParentClassLoader != null) {
            this.handlerParentClassLoader = handlerParentClassLoader;
        } else {
            this.handlerParentClassLoader = DynamicRuleManager.class.getClassLoader();
        }
    }

    public ReloadResult reload() {
        synchronized (lifecycleLock) {
            if (this.shutDown) {
                return ReloadResult.failure(0, 0, "DynamicRuleManager is shut down");
            }
            List<Path> currentBundlePaths = this.bundlePaths;
            CompiledRuleSet newRuleSet;
            try {
                newRuleSet = compiler.compile(currentBundlePaths, handlerParentClassLoader, testModeEnabled);
            } catch (Throwable ex) {
                if (ex instanceof VirtualMachineError) {
                    throw (VirtualMachineError) ex;
                }
                LOGGER.log(
                        Level.SEVERE,
                        "Failed to compile rules from " + currentBundlePaths + "; keeping previous rule set active",
                        ex);
                return buildFailureResult(ex);
            }

            Map<TargetMatcherSpec, RuleWhen> newTargetPhases =
                    ByteBuddyInstrumentationEngine.extractTargetPhases(newRuleSet);
            if (!instrumentationEngine.targetsChanged(newTargetPhases)) {
                RuleDispatcher.setRegistry(newRuleSet.getRegistry());
                this.activeRuleSet = newRuleSet;
                publishSuccessStatus(newRuleSet);
                LOGGER.log(
                        Level.INFO,
                        "Reloaded {0} rules across {1} bundles (logic-only update, 0 class retransformations)",
                        new Object[]{newRuleSet.size(), newRuleSet.getBundleCount()});
                return ReloadResult.success(
                        newRuleSet.getBundleCount(),
                        newRuleSet.size(),
                        false,
                        Collections.emptyList());
            }

            RuleRegistry previousRegistry = RuleDispatcher.getRegistry();
            try {
                RuleDispatcher.setRegistry(newRuleSet.getRegistry());
                List<String> retransformedNames = instrumentationEngine.applyTargetChanges(newTargetPhases);
                this.activeRuleSet = newRuleSet;
                publishSuccessStatus(newRuleSet);

                LOGGER.log(
                        Level.INFO,
                        "Reloaded {0} rules across {1} bundles with target delta; retransformed {2} loaded classes",
                        new Object[]{newRuleSet.size(), newRuleSet.getBundleCount(), retransformedNames.size()});

                return ReloadResult.success(
                        newRuleSet.getBundleCount(),
                        newRuleSet.size(),
                        true,
                        retransformedNames);
            } catch (Throwable ex) {
                RuleDispatcher.setRegistry(previousRegistry);
                if (ex instanceof VirtualMachineError) {
                    throw (VirtualMachineError) ex;
                }
                LOGGER.log(
                        Level.SEVERE,
                        "Failed to apply instrumentation changes; rolled back to previous rule registry",
                        ex);
                return buildFailureResult(ex);
            }
        }
    }

    private ReloadResult buildFailureResult(Throwable ex) {
        int currentBundleCount = 0;
        int currentRuleCount = 0;
        if (activeRuleSet != null) {
            currentBundleCount = activeRuleSet.getBundleCount();
            currentRuleCount = activeRuleSet.size();
        }
        String errorMessage = ex.getMessage();
        if (errorMessage == null || errorMessage.trim().isEmpty()) {
            errorMessage = ex.getClass().getName();
        }
        publishFailureStatus(errorMessage);
        return ReloadResult.failure(currentBundleCount, currentRuleCount, errorMessage);
    }

    public ReloadResult updateBundlePaths(List<Path> newBundlePaths) {
        List<Path> normalized = RuleFiles.normalizeBundlePaths(newBundlePaths);
        synchronized (lifecycleLock) {
            if (this.shutDown) {
                return ReloadResult.failure(0, 0, "DynamicRuleManager is shut down");
            }
            List<Path> previousBundlePaths = this.bundlePaths;
            this.bundlePaths = normalized;
            boolean succeeded = false;
            try {
                ReloadResult result = reload();
                succeeded = result.isSuccess();
                return result;
            } finally {
                if (!succeeded) {
                    this.bundlePaths = previousBundlePaths;
                }
            }
        }
    }

    public Set<Path> getWatchedDirectories() {
        synchronized (lifecycleLock) {
            Set<Path> dirs = new LinkedHashSet<>(DebouncedWatchService.defaultWatchedDirectories(bundlePaths));
            if (activeRuleSet != null) {
                for (CompiledRule rule : activeRuleSet.getCompiledRules()) {
                    HandlerSource source = rule.getDefinition().getHandlerSource();
                    if (source != null && source.getResolvedPath() != null) {
                        Path resolvedParent = source.getResolvedPath().toAbsolutePath().normalize().getParent();
                        if (resolvedParent != null && Files.isDirectory(resolvedParent)) {
                            dirs.add(resolvedParent);
                        }
                    }
                }
            }
            return Collections.unmodifiableSet(dirs);
        }
    }

    public void shutdown() {
        synchronized (lifecycleLock) {
            if (this.shutDown) {
                return;
            }
            this.shutDown = true;
            RuleDispatcher.setRegistry(RuleRegistry.empty());
            this.activeRuleSet = null;
            ByteRulesStatus.reset();
            instrumentationEngine.shutdown();
        }
    }

    public boolean isShutDown() {
        synchronized (lifecycleLock) {
            return this.shutDown;
        }
    }

    private void publishSuccessStatus(CompiledRuleSet ruleSet) {
        ByteRulesStatus.update(new AgentStatus(
                true,
                toBundleStatuses(ruleSet),
                ruleSet.getBundleCount(),
                ruleSet.size(),
                instrumentationEngine.getRetransformationCount(),
                System.currentTimeMillis(),
                true,
                null));
    }

    private void publishFailureStatus(String errorMessage) {
        boolean active = false;
        List<BundleStatus> bundles = Collections.emptyList();
        int bundleCount = 0;
        int ruleCount = 0;
        if (activeRuleSet != null) {
            active = true;
            bundles = toBundleStatuses(activeRuleSet);
            bundleCount = activeRuleSet.getBundleCount();
            ruleCount = activeRuleSet.size();
        }
        ByteRulesStatus.update(new AgentStatus(
                active,
                bundles,
                bundleCount,
                ruleCount,
                instrumentationEngine.getRetransformationCount(),
                System.currentTimeMillis(),
                false,
                errorMessage));
    }

    private static List<BundleStatus> toBundleStatuses(CompiledRuleSet ruleSet) {
        Map<String, Integer> countsByBundle = new HashMap<>();
        for (CompiledRule compiledRule : ruleSet.getCompiledRules()) {
            String bundleId = compiledRule.getBundleMetadata().getId();
            Integer existing = countsByBundle.get(bundleId);
            if (existing == null) {
                countsByBundle.put(bundleId, 1);
            } else {
                countsByBundle.put(bundleId, existing + 1);
            }
        }

        List<BundleMetadata> bundles = ruleSet.getBundles();
        List<BundleStatus> statuses = new ArrayList<>(bundles.size());
        for (BundleMetadata metadata : bundles) {
            Integer count = countsByBundle.get(metadata.getId());
            int ruleCount = 0;
            if (count != null) {
                ruleCount = count;
            }
            statuses.add(new BundleStatus(
                    metadata.getId(),
                    metadata.getName(),
                    metadata.getVersion(),
                    metadata.getDescription(),
                    metadata.getCategory(),
                    metadata.getTags(),
                    metadata.isEnabled(),
                    ruleCount));
        }
        return Collections.unmodifiableList(statuses);
    }

    public List<Path> getBundlePaths() {
        return bundlePaths;
    }

    public CompiledRuleSet getActiveRuleSet() {
        return activeRuleSet;
    }

    public long getRetransformationCount() {
        return instrumentationEngine.getRetransformationCount();
    }
}
