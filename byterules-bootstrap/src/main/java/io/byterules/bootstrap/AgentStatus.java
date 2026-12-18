package io.byterules.bootstrap;

import java.beans.ConstructorProperties;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class AgentStatus {

    public static final AgentStatus INACTIVE = new AgentStatus(
            false,
            Collections.<BundleStatus>emptyList(),
            0,
            0,
            0L,
            0L,
            false,
            null);

    private final boolean active;
    private final List<BundleStatus> bundles;
    private final int activeBundleCount;
    private final int activeRuleCount;
    private final long retransformationCount;
    private final long lastReloadEpochMillis;
    private final boolean lastReloadSuccess;
    private final String lastReloadError;

    @ConstructorProperties({
        "active",
        "bundles",
        "activeBundleCount",
        "activeRuleCount",
        "retransformationCount",
        "lastReloadEpochMillis",
        "lastReloadSuccess",
        "lastReloadError"
    })
    public AgentStatus(
            boolean active,
            List<BundleStatus> bundles,
            int activeBundleCount,
            int activeRuleCount,
            long retransformationCount,
            long lastReloadEpochMillis,
            boolean lastReloadSuccess,
            String lastReloadError) {
        this.active = active;
        this.bundles = copyBundles(bundles);
        this.activeBundleCount = requireNonNegativeInt(activeBundleCount, "activeBundleCount");
        this.activeRuleCount = requireNonNegativeInt(activeRuleCount, "activeRuleCount");
        this.retransformationCount = requireNonNegativeLong(retransformationCount, "retransformationCount");
        this.lastReloadEpochMillis = requireNonNegativeLong(lastReloadEpochMillis, "lastReloadEpochMillis");
        this.lastReloadSuccess = lastReloadSuccess;
        this.lastReloadError = lastReloadError;
    }

    public static AgentStatus inactive() {
        return INACTIVE;
    }

    private static List<BundleStatus> copyBundles(List<BundleStatus> bundles) {
        if (bundles == null || bundles.isEmpty()) {
            return Collections.emptyList();
        }
        List<BundleStatus> copy = new ArrayList<>(bundles.size());
        for (BundleStatus bundle : bundles) {
            if (bundle == null) {
                throw new IllegalArgumentException("bundles must not contain null elements");
            }
            copy.add(bundle);
        }
        return Collections.unmodifiableList(copy);
    }

    private static int requireNonNegativeInt(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + " must not be negative: " + value);
        }
        return value;
    }

    private static long requireNonNegativeLong(long value, String fieldName) {
        if (value < 0L) {
            throw new IllegalArgumentException(fieldName + " must not be negative: " + value);
        }
        return value;
    }

    public boolean isActive() {
        return active;
    }

    public List<BundleStatus> getBundles() {
        return bundles;
    }

    public int getActiveBundleCount() {
        return activeBundleCount;
    }

    public int getActiveRuleCount() {
        return activeRuleCount;
    }

    public long getRetransformationCount() {
        return retransformationCount;
    }

    public long getLastReloadEpochMillis() {
        return lastReloadEpochMillis;
    }

    public boolean isLastReloadSuccess() {
        return lastReloadSuccess;
    }

    public String getLastReloadError() {
        return lastReloadError;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AgentStatus)) {
            return false;
        }
        AgentStatus that = (AgentStatus) o;
        return active == that.active
                && activeBundleCount == that.activeBundleCount
                && activeRuleCount == that.activeRuleCount
                && retransformationCount == that.retransformationCount
                && lastReloadEpochMillis == that.lastReloadEpochMillis
                && lastReloadSuccess == that.lastReloadSuccess
                && Objects.equals(bundles, that.bundles)
                && Objects.equals(lastReloadError, that.lastReloadError);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                active,
                bundles,
                activeBundleCount,
                activeRuleCount,
                retransformationCount,
                lastReloadEpochMillis,
                lastReloadSuccess,
                lastReloadError);
    }

    @Override
    public String toString() {
        return "AgentStatus{"
                + "active=" + active
                + ", activeBundleCount=" + activeBundleCount
                + ", activeRuleCount=" + activeRuleCount
                + ", retransformationCount=" + retransformationCount
                + ", lastReloadEpochMillis=" + lastReloadEpochMillis
                + ", lastReloadSuccess=" + lastReloadSuccess
                + ", lastReloadError='" + lastReloadError + "'"
                + '}';
    }
}
