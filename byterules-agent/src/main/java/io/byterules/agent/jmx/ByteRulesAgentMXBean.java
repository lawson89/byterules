package io.byterules.agent.jmx;

import io.byterules.bootstrap.BundleStatus;

import javax.management.MXBean;
import java.util.List;

@MXBean
public interface ByteRulesAgentMXBean {

    boolean isActive();

    int getActiveBundleCount();

    int getActiveRuleCount();

    long getRetransformationCount();

    long getLastReloadEpochMillis();

    boolean isLastReloadSuccess();

    String getLastReloadError();

    List<BundleStatus> getBundles();

    String reload();
}
