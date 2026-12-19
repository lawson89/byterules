package io.byterules.agent.jmx;

import io.byterules.bootstrap.BundleStatus;
import io.byterules.bootstrap.ByteRulesStatus;

import java.util.List;

final class ByteRulesAgentMBeanImpl implements ByteRulesAgentMXBean {

    ByteRulesAgentMBeanImpl() {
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
}
