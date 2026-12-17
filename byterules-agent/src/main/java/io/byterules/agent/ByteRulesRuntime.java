package io.byterules.agent;

import io.byterules.agent.runtime.DynamicRuleManager;
import io.byterules.agent.runtime.ReloadResult;
import io.byterules.agent.watch.DebouncedWatchService;

import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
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
            DebouncedWatchService watchService,
            boolean watchEnabled,
            long debounceMillis) {
        this.ruleManager = ruleManager;
        this.watchService = watchService;
        this.watchEnabled = watchEnabled;
        this.debounceMillis = debounceMillis;
    }

    static ByteRulesRuntime start(Instrumentation inst, AgentConfig config) {
        DynamicRuleManager manager = new DynamicRuleManager(inst, config.getRulesFile());
        ReloadResult initial = manager.reload();
        if (!initial.isSuccess()) {
            throw new IllegalStateException(
                    "ByteRules failed initial rule load from "
                            + config.getRulesFile()
                            + ": "
                            + initial.getErrorMessage());
        }

        DebouncedWatchService watcher = null;
        if (config.isWatchEnabled()) {
            watcher = startWatcher(manager, config.getRulesFile(), config.getDebounceMillis());
        }
        return new ByteRulesRuntime(manager, watcher, config.isWatchEnabled(), config.getDebounceMillis());
    }

    synchronized void reconfigureOrReload(AgentConfig config) {
        Path currentRules = ruleManager.getRulesFile();
        Path requestedRules = config.getRulesFile();
        boolean rulesChanged = !currentRules.equals(requestedRules);
        boolean watchChanged = (this.watchEnabled != config.isWatchEnabled())
                || (this.debounceMillis != config.getDebounceMillis());

        ReloadResult result;
        if (rulesChanged) {
            result = ruleManager.updateRulesFile(requestedRules);
        } else {
            result = ruleManager.reload();
        }
        if (!result.isSuccess()) {
            LOGGER.log(Level.SEVERE, "ByteRules re-attach reload failed: {0}", result.getErrorMessage());
        }

        if (rulesChanged || watchChanged) {
            if (watchService != null) {
                watchService.stop();
                watchService = null;
            }
            this.watchEnabled = config.isWatchEnabled();
            this.debounceMillis = config.getDebounceMillis();
            if (config.isWatchEnabled()) {
                watchService = startWatcher(ruleManager, requestedRules, config.getDebounceMillis());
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
        ruleManager.shutdown();
    }

    DynamicRuleManager getRuleManager() {
        return ruleManager;
    }

    private static DebouncedWatchService startWatcher(
            final DynamicRuleManager manager,
            Path rulesFile,
            long debounceMillis) {
        final AtomicReference<DebouncedWatchService> watcherRef = new AtomicReference<DebouncedWatchService>();
        DebouncedWatchService watcher = new DebouncedWatchService(rulesFile, debounceMillis, new Runnable() {
            @Override
            public void run() {
                ReloadResult result = manager.reload();
                if (result.isSuccess()) {
                    DebouncedWatchService activeWatcher = watcherRef.get();
                    if (activeWatcher != null) {
                        activeWatcher.updateWatchedDirectories(manager.getWatchedDirectories());
                    }
                }
            }
        });
        watcherRef.set(watcher);
        try {
            watcher.start(manager.getWatchedDirectories());
            return watcher;
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING, "Failed to start DebouncedWatchService for " + rulesFile, ex);
            return null;
        }
    }
}
