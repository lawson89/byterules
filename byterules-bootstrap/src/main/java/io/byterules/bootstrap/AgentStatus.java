package io.byterules.bootstrap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable snapshot describing the runtime state of the ByteRules agent, loaded bundles, most
 * recent reload attempt, and cumulative runtime observability counters.
 *
 * <p>Published via {@link ByteRulesStatus#update(AgentStatus)} by the agent lifecycle and read
 * lock-free by host applications or health endpoints via {@link ByteRulesStatus#current()}.
 */
public final class AgentStatus {

    /**
     * Shared singleton snapshot representing an inactive agent with no loaded bundles, rules, or
     * runtime activity.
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
    private final long evaluatedCount;
    private final long auditCount;
    private final long blockedCount;
    private final long injectedCount;
    private final long ruleErrorCount;

    /**
     * Creates an immutable agent status snapshot with zeroed runtime observability counters.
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
        this(
                active,
                bundles,
                activeBundleCount,
                activeRuleCount,
                retransformationCount,
                lastReloadEpochMillis,
                lastReloadSuccess,
                lastReloadError,
                0L,
                0L,
                0L,
                0L,
                0L);
    }

    /**
     * Creates an immutable agent status snapshot including cumulative runtime observability
     * counters.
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
     * @param evaluatedCount cumulative rule handler evaluations (must be {@code >= 0})
     * @param auditCount cumulative dispatched {@code AUDIT} events (must be {@code >= 0})
     * @param blockedCount cumulative blocked invocations (must be {@code >= 0})
     * @param injectedCount cumulative dispatched {@code INJECT} events (must be {@code >= 0})
     * @param ruleErrorCount cumulative isolated {@code AUDIT} handler errors (must be {@code >= 0})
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
            String lastReloadError,
            long evaluatedCount,
            long auditCount,
            long blockedCount,
            long injectedCount,
            long ruleErrorCount) {
        this(
                active,
                copyBundles(bundles),
                activeBundleCount,
                activeRuleCount,
                retransformationCount,
                lastReloadEpochMillis,
                lastReloadSuccess,
                lastReloadError,
                evaluatedCount,
                auditCount,
                blockedCount,
                injectedCount,
                ruleErrorCount,
                true);
    }

    private AgentStatus(
            boolean active,
            List<BundleStatus> preValidatedBundles,
            int activeBundleCount,
            int activeRuleCount,
            long retransformationCount,
            long lastReloadEpochMillis,
            boolean lastReloadSuccess,
            String lastReloadError,
            long evaluatedCount,
            long auditCount,
            long blockedCount,
            long injectedCount,
            long ruleErrorCount,
            boolean validateBase) {
        this.active = active;
        this.bundles = preValidatedBundles;
        if (validateBase) {
            this.activeBundleCount = BootstrapStrings.requireNonNegativeInt(activeBundleCount, "activeBundleCount");
            this.activeRuleCount = BootstrapStrings.requireNonNegativeInt(activeRuleCount, "activeRuleCount");
            this.retransformationCount = BootstrapStrings.requireNonNegativeLong(
                    retransformationCount, "retransformationCount");
            this.lastReloadEpochMillis = BootstrapStrings.requireNonNegativeLong(
                    lastReloadEpochMillis, "lastReloadEpochMillis");
        } else {
            this.activeBundleCount = activeBundleCount;
            this.activeRuleCount = activeRuleCount;
            this.retransformationCount = retransformationCount;
            this.lastReloadEpochMillis = lastReloadEpochMillis;
        }
        this.lastReloadSuccess = lastReloadSuccess;
        this.lastReloadError = lastReloadError;
        this.evaluatedCount = BootstrapStrings.requireNonNegativeLong(evaluatedCount, "evaluatedCount");
        this.auditCount = BootstrapStrings.requireNonNegativeLong(auditCount, "auditCount");
        this.blockedCount = BootstrapStrings.requireNonNegativeLong(blockedCount, "blockedCount");
        this.injectedCount = BootstrapStrings.requireNonNegativeLong(injectedCount, "injectedCount");
        this.ruleErrorCount = BootstrapStrings.requireNonNegativeLong(ruleErrorCount, "ruleErrorCount");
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
     * Returns an {@code AgentStatus} containing this snapshot's lifecycle fields paired with the
     * supplied runtime observability counters.
     *
     * <p>Returns {@code this} without allocating when all five counters already match this
     * snapshot's values.
     *
     * @param evaluatedCount cumulative rule handler evaluations (must be {@code >= 0})
     * @param auditCount cumulative dispatched {@code AUDIT} events (must be {@code >= 0})
     * @param blockedCount cumulative blocked invocations (must be {@code >= 0})
     * @param injectedCount cumulative dispatched {@code INJECT} events (must be {@code >= 0})
     * @param ruleErrorCount cumulative isolated {@code AUDIT} handler errors (must be {@code >= 0})
     * @return {@code this} if all counters match, otherwise a new {@link AgentStatus} sharing the
     *     immutable bundle list
     * @throws IllegalArgumentException if any counter is negative
     */
    public AgentStatus withRuntimeCounts(
            long evaluatedCount,
            long auditCount,
            long blockedCount,
            long injectedCount,
            long ruleErrorCount) {
        BootstrapStrings.requireNonNegativeLong(evaluatedCount, "evaluatedCount");
        BootstrapStrings.requireNonNegativeLong(auditCount, "auditCount");
        BootstrapStrings.requireNonNegativeLong(blockedCount, "blockedCount");
        BootstrapStrings.requireNonNegativeLong(injectedCount, "injectedCount");
        BootstrapStrings.requireNonNegativeLong(ruleErrorCount, "ruleErrorCount");
        if (this.evaluatedCount == evaluatedCount
                && this.auditCount == auditCount
                && this.blockedCount == blockedCount
                && this.injectedCount == injectedCount
                && this.ruleErrorCount == ruleErrorCount) {
            return this;
        }
        return new AgentStatus(
                this.active,
                this.bundles,
                this.activeBundleCount,
                this.activeRuleCount,
                this.retransformationCount,
                this.lastReloadEpochMillis,
                this.lastReloadSuccess,
                this.lastReloadError,
                evaluatedCount,
                auditCount,
                blockedCount,
                injectedCount,
                ruleErrorCount,
                false);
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
     * Returns the cumulative count of rule handler evaluations performed through
     * {@link RuleDispatcher}.
     *
     * @return rule evaluation count ({@code >= 0})
     */
    public long getEvaluatedCount() {
        return evaluatedCount;
    }

    /**
     * Returns the cumulative count of {@code AUDIT} events dispatched through the audit sink.
     *
     * @return audit event count ({@code >= 0})
     */
    public long getAuditCount() {
        return auditCount;
    }

    /**
     * Returns the cumulative count of invocations blocked by {@link RuleBlockedException}.
     *
     * @return blocked invocation count ({@code >= 0})
     */
    public long getBlockedCount() {
        return blockedCount;
    }

    /**
     * Returns the cumulative count of {@code INJECT} events dispatched through the audit sink.
     *
     * @return injected event count ({@code >= 0})
     */
    public long getInjectedCount() {
        return injectedCount;
    }

    /**
     * Returns the cumulative count of isolated errors raised by {@code AUDIT} rule handlers.
     *
     * @return isolated rule error count ({@code >= 0})
     */
    public long getRuleErrorCount() {
        return ruleErrorCount;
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
                && evaluatedCount == that.evaluatedCount
                && auditCount == that.auditCount
                && blockedCount == that.blockedCount
                && injectedCount == that.injectedCount
                && ruleErrorCount == that.ruleErrorCount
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
                lastReloadError,
                evaluatedCount,
                auditCount,
                blockedCount,
                injectedCount,
                ruleErrorCount);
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
                + ", evaluatedCount=" + evaluatedCount
                + ", auditCount=" + auditCount
                + ", blockedCount=" + blockedCount
                + ", injectedCount=" + injectedCount
                + ", ruleErrorCount=" + ruleErrorCount
                + '}';
    }
}