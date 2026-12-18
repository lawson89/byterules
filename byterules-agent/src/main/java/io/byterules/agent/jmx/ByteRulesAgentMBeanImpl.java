package io.byterules.agent.jmx;

import io.byterules.agent.runtime.ReloadResult;
import io.byterules.bootstrap.BundleStatus;
import io.byterules.bootstrap.ByteRulesStatus;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

final class ByteRulesAgentMBeanImpl implements ByteRulesAgentMXBean {

    private final Supplier<ReloadResult> reloadAction;

    ByteRulesAgentMBeanImpl(Supplier<ReloadResult> reloadAction) {
        this.reloadAction = Objects.requireNonNull(reloadAction, "reloadAction must not be null");
    }

    @Override
    public boolean isActive() {
        return ByteRulesStatus.current().isActive();
    }

    @Override
    public int getActiveBundleCount() {
        return ByteRulesStatus.current().getActiveBundleCount();
    }

    @Override
    public int getActiveRuleCount() {
        return ByteRulesStatus.current().getActiveRuleCount();
    }

    @Override
    public long getRetransformationCount() {
        return ByteRulesStatus.current().getRetransformationCount();
    }

    @Override
    public long getLastReloadEpochMillis() {
        return ByteRulesStatus.current().getLastReloadEpochMillis();
    }

    @Override
    public boolean isLastReloadSuccess() {
        return ByteRulesStatus.current().isLastReloadSuccess();
    }

    @Override
    public String getLastReloadError() {
        return ByteRulesStatus.current().getLastReloadError();
    }

    @Override
    public List<BundleStatus> getBundles() {
        return ByteRulesStatus.current().getBundles();
    }

    @Override
    public String reload() {
        ReloadResult result = reloadAction.get();
        if (result == null) {
            return "Reload failed: no result returned";
        }
        if (result.isSuccess()) {
            return "Reloaded "
                    + result.getActiveRuleCount()
                    + " rules across "
                    + result.getActiveBundleCount()
                    + " bundles (retransformed "
                    + result.getRetransformedClasses().size()
                    + " classes)";
        }
        String error = result.getErrorMessage();
        if (error == null || error.trim().isEmpty()) {
            error = "unknown error";
        }
        return "Reload failed: "
                + error
                + " (kept "
                + result.getActiveRuleCount()
                + " rules across "
                + result.getActiveBundleCount()
                + " bundles active)";
    }
}
