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
    private boolean watchEnabled;
    private long debounceMillis;

    private ByteRulesRuntime(
            DynamicRuleManager ruleManager,
            boolean watchEnabled,
            long debounceMillis) {
        this.ruleManager = ruleManager;
        this.watchEnabled = watchEnabled;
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
                config.isWatchEnabled(),
                config.getDebounceMillis());
        if (config.isWatchEnabled()) {
            runtime.watchService = runtime.startWatcher(config.getBundlePaths(), config.getDebounceMillis());
        }
        ByteRulesJmxRegistrar.register(runtime::reloadAndRefreshWatcher);
        System.setProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY, "true");
        return runtime;
    }

    synchronized void reconfigureOrReload(AgentConfig config) {
        List<Path> currentBundles = ruleManager.getBundlePaths();
        List<Path> requestedBundles = config.getBundlePaths();
        boolean bundlesChanged = !currentBundles.equals(requestedBundles);
        boolean watchChanged = (this.watchEnabled != config.isWatchEnabled())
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

        if (bundlesChanged || watchChanged) {
            if (watchService != null) {
                watchService.stop();
                watchService = null;
            }
            this.watchEnabled = config.isWatchEnabled();
            this.debounceMillis = config.getDebounceMillis();
            if (config.isWatchEnabled()) {
                watchService = startWatcher(requestedBundles, config.getDebounceMillis());
            }
        } else if (watchService != null) {
            watchService.updateWatchedDirectories(ruleManager.getWatchedDirectories());
        }
    }

    synchronized void shutdown() {
        if (watchService != null) {
            watchService.stop();
            watchService = null;
        }
        ByteRulesJmxRegistrar.unregister();
        ruleManager.shutdown();
        ByteRulesStatus.reset();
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

    private ReloadResult reloadAndRefreshWatcher() {
        ReloadResult result = ruleManager.reload();
        if (result.isSuccess()) {
            synchronized (this) {
                if (watchService != null) {
                    watchService.updateWatchedDirectories(ruleManager.getWatchedDirectories());
                }
            }
        }
        return result;
    }
}