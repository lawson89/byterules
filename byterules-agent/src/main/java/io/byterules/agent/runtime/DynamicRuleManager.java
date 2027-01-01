package io.byterules.agent.runtime;

import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.RuleFiles;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.AgentStatus;
import io.byterules.bootstrap.BundleStatus;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.bootstrap.RuleRegistry;

import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Coordinates compilation, atomic {@link RuleRegistry} hot-swapping, delta class retransformation,
 * rollback on failure, and {@link ByteRulesStatus} publication for active rule bundles.
 */
public final class DynamicRuleManager {

    private static final Logger LOGGER = Logger.getLogger(DynamicRuleManager.class.getName());

    private final RuleSetCompiler compiler;
    private final ByteBuddyInstrumentationEngine instrumentationEngine;
    private volatile List<Path> bundlePaths;
    private final boolean testModeEnabled;
    private final ClassLoader handlerParentClassLoader;
    private final Object lifecycleLock = new Object();

    private CompiledRuleSet activeRuleSet;
    private boolean shutDown = false;

    /**
     * Creates a rule manager for a single bundle path using default compiler and system test-mode
     * settings.
     *
     * @param instrumentation JVM {@link Instrumentation} instance
     * @param bundlePath bundle directory or manifest path
     */
    public DynamicRuleManager(Instrumentation instrumentation, Path bundlePath) {
        this(
                instrumentation,
                Collections.singletonList(Objects.requireNonNull(bundlePath, "bundlePath must not be null")));
    }

    /**
     * Creates a rule manager for one or more bundle paths using default compiler and system
     * test-mode settings.
     *
     * @param instrumentation JVM {@link Instrumentation} instance
     * @param bundlePaths bundle directories or manifest paths
     */
    public DynamicRuleManager(Instrumentation instrumentation, List<Path> bundlePaths) {
        this(
                instrumentation,
                new RuleSetCompiler(),
                bundlePaths,
                BundleLoader.isTestModeEnabled(),
                DynamicRuleManager.class.getClassLoader());
    }

    /**
     * Creates a rule manager with explicit compiler, test-mode flag, and handler parent classloader.
     *
     * @param instrumentation JVM {@link Instrumentation} instance
     * @param compiler rule set compiler
     * @param bundlePaths bundle directories or manifest paths
     * @param testModeEnabled whether {@link io.byterules.agent.config.RuleMode#TEST} rules are enabled
     * @param handlerParentClassLoader parent classloader for compiled Java handlers (defaults to this class's loader)
     */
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

    /**
     * Compiles the configured bundles and atomically installs the new {@link RuleRegistry}.
     *
     * <p>Skips class retransformation for logic-only updates. On compilation or retransformation
     * failure, retains the previous rule set and publishes the error in {@link ByteRulesStatus}.
     *
     * @return the outcome of the reload attempt
     */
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
                publishStatus(newRuleSet, true, null);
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
                publishStatus(newRuleSet, true, null);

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
        publishStatus(this.activeRuleSet, false, errorMessage);
        return ReloadResult.failure(currentBundleCount, currentRuleCount, errorMessage);
    }

    /**
     * Atomically replaces the configured bundle paths and triggers a {@link #reload()}, restoring
     * the previous bundle paths if the reload fails.
     *
     * @param newBundlePaths replacement bundle directories or manifest paths
     * @return the outcome of the reload attempt
     */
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

    /** Clears the active registry, resets {@link ByteRulesStatus}, and removes installed instrumentation. */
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

    /** Returns {@code true} if {@link #shutdown()} has been called on this manager. */
    public boolean isShutDown() {
        synchronized (lifecycleLock) {
            return this.shutDown;
        }
    }

    private void publishStatus(CompiledRuleSet ruleSet, boolean reloadSuccess, String errorMessage) {
        boolean active = false;
        List<BundleStatus> bundles = Collections.emptyList();
        int bundleCount = 0;
        int ruleCount = 0;
        if (ruleSet != null) {
            active = true;
            bundles = toBundleStatuses(ruleSet);
            bundleCount = ruleSet.getBundleCount();
            ruleCount = ruleSet.size();
        }
        ByteRulesStatus.update(new AgentStatus(
                active,
                bundles,
                bundleCount,
                ruleCount,
                instrumentationEngine.getRetransformationCount(),
                System.currentTimeMillis(),
                reloadSuccess,
                errorMessage));
    }

    private static List<BundleStatus> toBundleStatuses(CompiledRuleSet ruleSet) {
        List<BundleMetadata> bundles = ruleSet.getBundles();
        List<BundleStatus> statuses = new ArrayList<>(bundles.size());
        for (BundleMetadata metadata : bundles) {
            int ruleCount = ruleSet.getCompiledRuleCount(metadata.getId());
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

    /** Returns the currently configured unmodifiable list of normalized bundle paths. */
    public List<Path> getBundlePaths() {
        return bundlePaths;
    }

    /** Returns the cumulative number of class retransformations executed by this manager. */
    public long getRetransformationCount() {
        return instrumentationEngine.getRetransformationCount();
    }
}
