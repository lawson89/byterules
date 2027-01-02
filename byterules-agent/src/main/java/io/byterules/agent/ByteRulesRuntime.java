package io.byterules.agent;

import io.byterules.agent.audit.AsyncStderrAuditSink;
import io.byterules.agent.audit.UdpAuditSink;
import io.byterules.agent.runtime.DynamicRuleManager;
import io.byterules.agent.runtime.ReloadResult;
import io.byterules.agent.watch.ReloadTriggerWatcher;
import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleDispatcher;

import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

final class ByteRulesRuntime {

    private static final Logger LOGGER = Logger.getLogger(ByteRulesRuntime.class.getName());
    private static final AuditSink NO_OP_AUDIT_SINK = new AuditSink() {
        @Override
        public void audit(String message) {
        }

        @Override
        public void audit(AuditEvent event) {
        }
    };

    private final DynamicRuleManager ruleManager;
    private volatile ReloadTriggerWatcher triggerWatcher;
    private volatile boolean shutDown = false;
    private AuditSink installedPrimarySink;
    private UdpAuditSink udpAuditSink;

    private ByteRulesRuntime(DynamicRuleManager ruleManager) {
        this.ruleManager = ruleManager;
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

        ByteRulesRuntime runtime = new ByteRulesRuntime(manager);
        if (RuleDispatcher.isDefaultAuditSink()) {
            runtime.installConfiguredPrimarySink(config.getAuditStderrMode());
        }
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

    synchronized void shutdown() {
        this.shutDown = true;
        if (triggerWatcher != null) {
            triggerWatcher.stop();
            triggerWatcher = null;
        }
        stopAndUnregisterUdpSink();
        stopAndUnregisterPrimarySink();
        ruleManager.shutdown();
        System.clearProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY);
    }

    private void installConfiguredPrimarySink(AuditStderrMode mode) {
        if (mode == AuditStderrMode.ASYNC) {
            AsyncStderrAuditSink sink = new AsyncStderrAuditSink();
            sink.start();
            RuleDispatcher.setAuditSink(sink);
            this.installedPrimarySink = sink;
        } else if (mode == AuditStderrMode.OFF) {
            RuleDispatcher.setAuditSink(NO_OP_AUDIT_SINK);
            this.installedPrimarySink = NO_OP_AUDIT_SINK;
        } else {
            RuleDispatcher.setAuditSink(null);
            this.installedPrimarySink = null;
        }
    }

    private void closeInstalledAsyncSink() {
        if (this.installedPrimarySink instanceof AsyncStderrAuditSink) {
            ((AsyncStderrAuditSink) this.installedPrimarySink).close();
        }
    }

    private void stopAndUnregisterPrimarySink() {
        AuditSink previous = this.installedPrimarySink;
        closeInstalledAsyncSink();
        if (previous != null && RuleDispatcher.getAuditSink() == previous) {
            RuleDispatcher.setAuditSink(null);
        }
        this.installedPrimarySink = null;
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