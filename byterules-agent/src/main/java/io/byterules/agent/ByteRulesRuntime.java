package io.byterules.agent;

import io.byterules.agent.audit.UdpAuditSink;
import io.byterules.agent.jmx.ByteRulesJmxRegistrar;
import io.byterules.agent.runtime.DynamicRuleManager;
import io.byterules.agent.runtime.ReloadResult;
import io.byterules.agent.watch.DebouncedWatchService;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleDispatcher;

import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

final class ByteRulesRuntime {

    private static final Logger LOGGER = Logger.getLogger(ByteRulesRuntime.class.getName());

    private final DynamicRuleManager ruleManager;
    private volatile DebouncedWatchService watchService;
    private volatile boolean shutDown = false;
    private ReloadPolicy reloadPolicy;
    private boolean jmxEnabled;
    private long debounceMillis;
    private UdpAuditSink udpAuditSink;
    private int auditUdpPort;
    private String auditAppName;

    private ByteRulesRuntime(
            DynamicRuleManager ruleManager,
            ReloadPolicy reloadPolicy,
            boolean jmxEnabled,
            long debounceMillis,
            int auditUdpPort,
            String auditAppName) {
        this.ruleManager = ruleManager;
        this.reloadPolicy = reloadPolicy;
        this.jmxEnabled = jmxEnabled;
        this.debounceMillis = debounceMillis;
        this.auditUdpPort = auditUdpPort;
        this.auditAppName = auditAppName;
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
                config.getDebounceMillis(),
                config.getAuditUdpPort(),
                config.getAuditAppName());
        if (config.getReloadPolicy() == ReloadPolicy.WATCH) {
            runtime.watchService = runtime.startWatcher(config.getBundlePaths(), config.getDebounceMillis());
        }
        if (config.isJmxEnabled()) {
            ByteRulesJmxRegistrar.register();
        }
        if (config.isAuditUdpEnabled()) {
            runtime.startAndRegisterUdpSink(config.getAuditUdpPort(), config.getAuditAppName());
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
        if (shutDown) {
            return;
        }
        ReloadResult result = ruleManager.reload();
        if (!result.isSuccess()) {
            LOGGER.log(Level.SEVERE, "ByteRules manual reload failed: {0}", result.getErrorMessage());
            return;
        }
        if (watchService != null) {
            watchService.updateWatchedDirectories(ruleManager.getWatchedDirectories());
        }
    }

    synchronized void reconfigureOrReload(AgentConfig config) {
        if (shutDown) {
            return;
        }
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
            boolean auditPortChangeAttempted = config.isAuditUdpPortExplicit()
                    && config.getAuditUdpPort() != this.auditUdpPort;
            boolean auditAppChangeAttempted = config.isAuditAppNameExplicit()
                    && !Objects.equals(config.getAuditAppName(), this.auditAppName);
            boolean auditUdpChangeAttempted = auditPortChangeAttempted || auditAppChangeAttempted;
            if (bundlesChanged || policyChangeAttempted || jmxChangeAttempted || auditUdpChangeAttempted) {
                LOGGER.log(
                        Level.WARNING,
                        "ByteRules reconfiguration rejected under reload=MANUAL "
                                + "(bundlesChanged={0}, policyChangeAttempted={1}, jmxChangeAttempted={2}, auditUdpChangeAttempted={3})",
                        new Object[]{bundlesChanged, policyChangeAttempted, jmxChangeAttempted, auditUdpChangeAttempted});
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
            LOGGER.log(
                    Level.SEVERE,
                    "ByteRules re-attach reload failed; preserving previous runtime configuration: {0}",
                    result.getErrorMessage());
            return;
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

        int nextAuditPort = this.auditUdpPort;
        if (config.isAuditUdpPortExplicit()) {
            nextAuditPort = config.getAuditUdpPort();
        }
        String nextAuditAppName = this.auditAppName;
        if (config.isAuditAppNameExplicit()) {
            nextAuditAppName = config.getAuditAppName();
        }
        if (nextAuditPort != this.auditUdpPort || !Objects.equals(nextAuditAppName, this.auditAppName)) {
            stopAndUnregisterUdpSink();
            this.auditUdpPort = nextAuditPort;
            this.auditAppName = nextAuditAppName;
            if (this.auditUdpPort > AgentConfig.NO_AUDIT_UDP_PORT) {
                startAndRegisterUdpSink(this.auditUdpPort, this.auditAppName);
            }
        }
    }

    synchronized void shutdown() {
        this.shutDown = true;
        if (watchService != null) {
            watchService.stop();
            watchService = null;
        }
        stopAndUnregisterUdpSink();
        if (this.jmxEnabled) {
            ByteRulesJmxRegistrar.unregister();
        }
        ruleManager.shutdown();
        System.clearProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY);
    }

    private void startAndRegisterUdpSink(int port, String appName) {
        try {
            UdpAuditSink sink = new UdpAuditSink(port, appName);
            sink.start();
            RuleDispatcher.addAuditSink(sink);
            this.udpAuditSink = sink;
        } catch (RuntimeException ex) {
            LOGGER.log(
                    Level.WARNING,
                    "Failed to start UDP audit sink on 127.0.0.1:" + port + "; continuing without UDP audit",
                    ex);
        }
    }

    private void stopAndUnregisterUdpSink() {
        if (this.udpAuditSink != null) {
            RuleDispatcher.removeAuditSink(this.udpAuditSink);
            this.udpAuditSink.close();
            this.udpAuditSink = null;
        }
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
        if (shutDown) {
            return;
        }
        ReloadResult result = ruleManager.reload();
        if (result.isSuccess() && !shutDown) {
            DebouncedWatchService currentWatcher = this.watchService;
            if (currentWatcher != null) {
                currentWatcher.updateWatchedDirectories(ruleManager.getWatchedDirectories());
            }
        }
    }
}
