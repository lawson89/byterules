package io.byterules.agent;

import io.byterules.agent.jmx.ByteRulesJmxRegistrar;
import io.byterules.agent.runtime.DynamicRuleManager;
import io.byterules.agent.runtime.ReloadResult;
import io.byterules.agent.watch.DebouncedWatchService;
import io.byterules.bootstrap.ByteRulesStatus;

import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

final class ByteRulesRuntime {

    private static final Logger LOGGER = Logger.getLogger(ByteRulesRuntime.class.getName());

    private final DynamicRuleManager ruleManager;
    private DebouncedWatchService watchService;
    private ReloadPolicy reloadPolicy;
    private boolean jmxEnabled;
    private long debounceMillis;

    private ByteRulesRuntime(
            DynamicRuleManager ruleManager,
            ReloadPolicy reloadPolicy,
            boolean jmxEnabled,
            long debounceMillis) {
        this.ruleManager = ruleManager;
        this.reloadPolicy = reloadPolicy;
        this.jmxEnabled = jmxEnabled;
        this.debounceMillis = debounceMillis;
    }

    static ByteRulesRuntime start(Instrumentation inst, AgentConfig config) {
        DynamicRuleManager manager = new DynamicRuleManager(inst, config.getBundlePaths());
        ReloadResult initial = manager.reload();
        if (!initial.isSuccess()) {
            throw new IllegalStateException(
                    "ByteRules failed initial bundle load from "
                            + config.getBundlePaths()
                            + ": "
                            + initial.getErrorMessage());
        }

        ByteRulesRuntime runtime = new ByteRulesRuntime(
                manager,
                config.getReloadPolicy(),
                config.isJmxEnabled(),
                config.getDebounceMillis());
        if (config.getReloadPolicy() == ReloadPolicy.WATCH) {
            runtime.watchService = runtime.startWatcher(config.getBundlePaths(), config.getDebounceMillis());
        }
        if (config.isJmxEnabled()) {
            ByteRulesJmxRegistrar.register();
        }
        System.setProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY, "true");
        return runtime;
    }

    synchronized ReloadPolicy getReloadPolicy() {
        return reloadPolicy;
    }

    synchronized boolean isWatchActive() {
        return watchService != null && watchService.isRunning();
    }

    synchronized void reloadExistingBundles() {
        ReloadResult result = ruleManager.reload();
        if (!result.isSuccess()) {
            LOGGER.log(Level.SEVERE, "ByteRules manual reload failed: {0}", result.getErrorMessage());
        }
    }

    synchronized void reconfigureOrReload(AgentConfig config) {
        if (this.reloadPolicy == ReloadPolicy.NONE) {
            LOGGER.log(
                    Level.WARNING,
                    "ByteRules reload/reconfiguration rejected: reload policy is NONE");
            return;
        }

        List<Path> currentBundles = ruleManager.getBundlePaths();
        List<Path> requestedBundles = config.getBundlePaths();
        boolean bundlesChanged = !currentBundles.equals(requestedBundles);

        if (this.reloadPolicy == ReloadPolicy.MANUAL) {
            boolean policyChangeAttempted = config.isReloadPolicyExplicit()
                    && config.getReloadPolicy() != ReloadPolicy.MANUAL;
            boolean jmxChangeAttempted = config.isJmxExplicit()
                    && config.isJmxEnabled() != this.jmxEnabled;
            if (bundlesChanged || policyChangeAttempted || jmxChangeAttempted) {
                LOGGER.log(
                        Level.WARNING,
                        "ByteRules reconfiguration rejected under reload=MANUAL "
                                + "(bundlesChanged={0}, policyChangeAttempted={1}, jmxChangeAttempted={2})",
                        new Object[]{bundlesChanged, policyChangeAttempted, jmxChangeAttempted});
                return;
            }
            reloadExistingBundles();
            return;
        }

        ReloadPolicy nextPolicy = this.reloadPolicy;
        if (config.isReloadPolicyExplicit()) {
            nextPolicy = config.getReloadPolicy();
        }
        boolean nextWatchEnabled = (nextPolicy == ReloadPolicy.WATCH);
        boolean watchChanged = (this.reloadPolicy != nextPolicy)
                || (this.debounceMillis != config.getDebounceMillis());

        ReloadResult result;
        if (bundlesChanged) {
            result = ruleManager.updateBundlePaths(requestedBundles);
        } else {
            result = ruleManager.reload();
        }
        if (!result.isSuccess()) {
            LOGGER.log(Level.SEVERE, "ByteRules re-attach reload failed: {0}", result.getErrorMessage());
        }

        this.reloadPolicy = nextPolicy;
        if (bundlesChanged || watchChanged) {
            if (watchService != null) {
                watchService.stop();
                watchService = null;
            }
            this.debounceMillis = config.getDebounceMillis();
            if (nextWatchEnabled) {
                watchService = startWatcher(requestedBundles, config.getDebounceMillis());
            }
        } else if (watchService != null) {
            watchService.updateWatchedDirectories(ruleManager.getWatchedDirectories());
        }

        if (config.isJmxExplicit() && config.isJmxEnabled() != this.jmxEnabled) {
            this.jmxEnabled = config.isJmxEnabled();
            if (this.jmxEnabled) {
                ByteRulesJmxRegistrar.register();
            } else {
                ByteRulesJmxRegistrar.unregister();
            }
        }
    }

    synchronized void shutdown() {
        if (watchService != null) {
            watchService.stop();
            watchService = null;
        }
        if (this.jmxEnabled) {
            ByteRulesJmxRegistrar.unregister();
        }
        ruleManager.shutdown();
        System.clearProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY);
    }

    private DebouncedWatchService startWatcher(List<Path> bundlePaths, long debounceMillis) {
        DebouncedWatchService watcher = new DebouncedWatchService(bundlePaths, debounceMillis, this::onWatchReload);
        try {
            watcher.start(ruleManager.getWatchedDirectories());
            return watcher;
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING, "Failed to start DebouncedWatchService for " + bundlePaths, ex);
            return null;
        }
    }

    private void onWatchReload() {
        reloadAndRefreshWatcher();
    }

    private void reloadAndRefreshWatcher() {
        ReloadResult result = ruleManager.reload();
        if (result.isSuccess()) {
            synchronized (this) {
                if (watchService != null) {
                    watchService.updateWatchedDirectories(ruleManager.getWatchedDirectories());
                }
            }
        }
    }
}
