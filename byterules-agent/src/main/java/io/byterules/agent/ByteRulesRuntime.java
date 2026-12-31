package io.byterules.agent;

import io.byterules.agent.audit.UdpAuditSink;
import io.byterules.agent.runtime.DynamicRuleManager;
import io.byterules.agent.runtime.ReloadResult;
import io.byterules.agent.watch.ReloadTriggerWatcher;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleDispatcher;

import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

final class ByteRulesRuntime {

    private static final Logger LOGGER = Logger.getLogger(ByteRulesRuntime.class.getName());

    private final DynamicRuleManager ruleManager;
    private volatile ReloadTriggerWatcher triggerWatcher;
    private volatile boolean shutDown = false;
    private AgentConfig activeConfig;
    private UdpAuditSink udpAuditSink;

    private ByteRulesRuntime(DynamicRuleManager ruleManager, AgentConfig activeConfig) {
        this.ruleManager = ruleManager;
        this.activeConfig = activeConfig;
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

        ByteRulesRuntime runtime = new ByteRulesRuntime(manager, config);
        if (config.getReloadPolicy() == ReloadPolicy.WATCH) {
            runtime.triggerWatcher = runtime.startWatcher(config.getBundlePaths(), config.getPollMillis());
        }
        if (config.isAuditUdpEnabled()) {
            runtime.startAndRegisterUdpSink(config.getAuditUdpPort(), config.getAuditAppName());
        }
        System.setProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY, "true");
        return runtime;
    }

    synchronized boolean isWatchActive() {
        return triggerWatcher != null && triggerWatcher.isRunning();
    }

    synchronized void handleReattach(String agentArgs, String mode) {
        if (shutDown) {
            return;
        }
        ReloadPolicy currentPolicy = this.activeConfig.getReloadPolicy();
        if (currentPolicy == ReloadPolicy.NONE) {
            LOGGER.log(
                    Level.WARNING,
                    "ByteRules agent reload/reconfiguration via {0} rejected: reload policy is NONE",
                    mode);
            return;
        }
        if (agentArgs == null || agentArgs.trim().isEmpty()) {
            LOGGER.log(
                    Level.INFO,
                    "ByteRules agent already initialized ({0}); reloading existing bundles under reload={1}",
                    new Object[]{mode, currentPolicy});
            reloadExistingBundles();
            return;
        }
        AgentConfig requested = AgentConfig.parse(agentArgs);
        LOGGER.log(
                Level.INFO,
                "ByteRules agent already initialized ({0}); reloading/reconfiguring rules",
                mode);
        reconfigureOrReload(requested);
    }

    synchronized void reloadExistingBundles() {
        if (shutDown) {
            return;
        }
        ReloadResult result = ruleManager.reload();
        if (!result.isSuccess()) {
            LOGGER.log(Level.SEVERE, "ByteRules manual reload failed: {0}", result.getErrorMessage());
        }
    }

    private synchronized void reconfigureOrReload(AgentConfig requested) {
        if (shutDown) {
            return;
        }

        List<Path> currentBundles = ruleManager.getBundlePaths();
        List<Path> requestedBundles = requested.getBundlePaths();
        boolean bundlesChanged = !currentBundles.equals(requestedBundles);

        if (this.activeConfig.getReloadPolicy() == ReloadPolicy.MANUAL) {
            boolean policyChangeAttempted = requested.isPolicyChangeAttemptedFrom(this.activeConfig);
            boolean pollChangeAttempted = requested.isPollMillisChangeAttemptedFrom(this.activeConfig);
            boolean auditUdpChangeAttempted = requested.isAuditUdpChangeAttemptedFrom(this.activeConfig);
            if (bundlesChanged || policyChangeAttempted || pollChangeAttempted || auditUdpChangeAttempted) {
                LOGGER.log(
                        Level.WARNING,
                        "ByteRules reconfiguration rejected under reload=MANUAL "
                                + "(bundlesChanged={0}, policyChangeAttempted={1}, pollChangeAttempted={2}, auditUdpChangeAttempted={3})",
                        new Object[]{bundlesChanged, policyChangeAttempted, pollChangeAttempted, auditUdpChangeAttempted});
                return;
            }
            reloadExistingBundles();
            return;
        }

        AgentConfig nextConfig = requested.resolveAgainst(this.activeConfig);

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

        boolean watchChanged = (this.activeConfig.getReloadPolicy() != nextConfig.getReloadPolicy())
                || (this.activeConfig.getPollMillis() != nextConfig.getPollMillis());
        if (bundlesChanged || watchChanged) {
            if (triggerWatcher != null) {
                triggerWatcher.stop();
                triggerWatcher = null;
            }
            if (nextConfig.getReloadPolicy() == ReloadPolicy.WATCH) {
                triggerWatcher = startWatcher(nextConfig.getBundlePaths(), nextConfig.getPollMillis());
            }
        }

        boolean auditChanged = (this.activeConfig.getAuditUdpPort() != nextConfig.getAuditUdpPort())
                || !Objects.equals(this.activeConfig.getAuditAppName(), nextConfig.getAuditAppName());
        if (auditChanged) {
            stopAndUnregisterUdpSink();
            if (nextConfig.isAuditUdpEnabled()) {
                startAndRegisterUdpSink(nextConfig.getAuditUdpPort(), nextConfig.getAuditAppName());
            }
        }
        this.activeConfig = nextConfig;
    }

    synchronized void shutdown() {
        this.shutDown = true;
        if (triggerWatcher != null) {
            triggerWatcher.stop();
            triggerWatcher = null;
        }
        stopAndUnregisterUdpSink();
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

    private ReloadTriggerWatcher startWatcher(List<Path> bundlePaths, long pollMillis) {
        ReloadTriggerWatcher watcher = new ReloadTriggerWatcher(bundlePaths, pollMillis, this::onTriggerReload);
        watcher.start();
        return watcher;
    }

    private void onTriggerReload() {
        if (shutDown) {
            return;
        }
        ruleManager.reload();
    }
}
