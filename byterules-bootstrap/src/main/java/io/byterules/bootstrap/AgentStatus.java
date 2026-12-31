package io.byterules.bootstrap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable snapshot describing the runtime state of the ByteRules agent, loaded bundles, and
 * most recent reload attempt.
 *
 * <p>Published via {@link ByteRulesStatus#update(AgentStatus)} by the agent lifecycle and read
 * lock-free by host applications or health endpoints via {@link ByteRulesStatus#current()}.
 */
public final class AgentStatus {

    /**
     * Shared singleton snapshot representing an inactive agent with no loaded bundles or rules.
     */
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

    /**
     * Creates an immutable agent status snapshot.
     *
     * <p>Invoked by the agent runtime (for example, {@code DynamicRuleManager}) after startup,
     * reload, or failure, or by tests constructing expected snapshots. Makes a defensive
     * unmodifiable copy of {@code bundles}.
     *
     * @param active whether the agent is currently active
     * @param bundles loaded bundle snapshots ({@code null}/empty produces an empty list; elements
     *     must not be {@code null})
     * @param activeBundleCount number of currently active bundles (must be {@code >= 0})
     * @param activeRuleCount number of currently active compiled rules (must be {@code >= 0})
     * @param retransformationCount cumulative class retransformation count (must be {@code >= 0})
     * @param lastReloadEpochMillis epoch timestamp in milliseconds of the last reload attempt
     *     (must be {@code >= 0})
     * @param lastReloadSuccess whether the most recent reload attempt succeeded
     * @param lastReloadError error message from the most recent failed reload, or {@code null}
     * @throws IllegalArgumentException if {@code bundles} contains a {@code null} element or any
     *     numeric count/timestamp is negative
     */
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
        this.activeBundleCount = BootstrapStrings.requireNonNegativeInt(activeBundleCount, "activeBundleCount");
        this.activeRuleCount = BootstrapStrings.requireNonNegativeInt(activeRuleCount, "activeRuleCount");
        this.retransformationCount = BootstrapStrings.requireNonNegativeLong(retransformationCount, "retransformationCount");
        this.lastReloadEpochMillis = BootstrapStrings.requireNonNegativeLong(lastReloadEpochMillis, "lastReloadEpochMillis");
        this.lastReloadSuccess = lastReloadSuccess;
        this.lastReloadError = lastReloadError;
    }

    /**
     * Returns the shared {@link #INACTIVE} agent status snapshot.
     *
     * @return the inactive status singleton (never {@code null})
     */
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

    /**
     * Reports whether the ByteRules agent is currently active.
     *
     * @return {@code true} if active; {@code false} otherwise
     */
    public boolean isActive() {
        return active;
    }

    /**
     * Returns an unmodifiable list of loaded {@link BundleStatus} snapshots.
     *
     * @return the bundle status list (never {@code null})
     */
    public List<BundleStatus> getBundles() {
        return bundles;
    }

    /**
     * Returns the number of currently active (enabled) bundles.
     *
     * @return active bundle count ({@code >= 0})
     */
    public int getActiveBundleCount() {
        return activeBundleCount;
    }

    /**
     * Returns the total number of currently active compiled rules.
     *
     * @return active rule count ({@code >= 0})
     */
    public int getActiveRuleCount() {
        return activeRuleCount;
    }

    /**
     * Returns the cumulative count of class retransformations performed by the agent.
     *
     * @return retransformation count ({@code >= 0})
     */
    public long getRetransformationCount() {
        return retransformationCount;
    }

    /**
     * Returns the epoch millisecond timestamp of the most recent reload attempt.
     *
     * @return last reload timestamp in milliseconds since the Unix epoch ({@code >= 0})
     */
    public long getLastReloadEpochMillis() {
        return lastReloadEpochMillis;
    }

    /**
     * Reports whether the most recent reload attempt succeeded.
     *
     * @return {@code true} if the last reload succeeded; {@code false} otherwise
     */
    public boolean isLastReloadSuccess() {
        return lastReloadSuccess;
    }

    /**
     * Returns the error message from the most recent failed reload attempt, if any.
     *
     * @return the error message, or {@code null} if the last reload succeeded or none occurred
     */
    public String getLastReloadError() {
        return lastReloadError;
    }

    /**
     * Compares this snapshot to another object for value equality across all fields.
     *
     * @param o the object to compare with
     * @return {@code true} if {@code o} is an {@code AgentStatus} with equal field values
     */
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

    /**
     * Computes a hash code consistent with {@link #equals(Object)}.
     *
     * @return hash code over all status fields
     */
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

    /**
     * Returns a concise diagnostic summary of this status snapshot.
     *
     * @return a human-readable representation of the agent status
     */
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
