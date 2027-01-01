package io.byterules.agent.runtime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable summary returned by {@link DynamicRuleManager#reload()} and
 * {@link DynamicRuleManager#updateBundlePaths(List)}.
 */
public final class ReloadResult {

    private final boolean success;
    private final int activeBundleCount;
    private final int activeRuleCount;
    private final boolean targetsChanged;
    private final List<String> retransformedClasses;
    private final String errorMessage;

    private ReloadResult(
            boolean success,
            int activeBundleCount,
            int activeRuleCount,
            boolean targetsChanged,
            List<String> retransformedClasses,
            String errorMessage) {
        this.success = success;
        this.activeBundleCount = activeBundleCount;
        this.activeRuleCount = activeRuleCount;
        this.targetsChanged = targetsChanged;
        if (retransformedClasses == null || retransformedClasses.isEmpty()) {
            this.retransformedClasses = Collections.emptyList();
        } else {
            this.retransformedClasses = Collections.unmodifiableList(new ArrayList<>(retransformedClasses));
        }
        this.errorMessage = errorMessage;
    }

    /**
     * Creates a successful reload result.
     *
     * @param activeBundleCount number of active bundles after reload
     * @param activeRuleCount number of active compiled rules after reload
     * @param targetsChanged whether instrumentation target matchers changed
     * @param retransformedClasses names of loaded classes retransformed during reload
     * @return the successful {@link ReloadResult}
     */
    public static ReloadResult success(
            int activeBundleCount,
            int activeRuleCount,
            boolean targetsChanged,
            List<String> retransformedClasses) {
        return new ReloadResult(true, activeBundleCount, activeRuleCount, targetsChanged, retransformedClasses, null);
    }

    /**
     * Creates a failed reload result reflecting the previously retained active counts.
     *
     * @param activeBundleCount number of bundles remaining active
     * @param activeRuleCount number of rules remaining active
     * @param errorMessage failure summary
     * @return the failed {@link ReloadResult}
     */
    public static ReloadResult failure(int activeBundleCount, int activeRuleCount, String errorMessage) {
        return new ReloadResult(
                false,
                activeBundleCount,
                activeRuleCount,
                false,
                Collections.emptyList(),
                errorMessage);
    }

    /** Returns {@code true} if the reload succeeded. */
    public boolean isSuccess() {
        return success;
    }

    /** Returns the number of active bundles after the reload attempt. */
    public int getActiveBundleCount() {
        return activeBundleCount;
    }

    /** Returns the number of active compiled rules after the reload attempt. */
    public int getActiveRuleCount() {
        return activeRuleCount;
    }

    /** Returns {@code true} if instrumentation targets changed and triggered delta retransformation. */
    public boolean isTargetsChanged() {
        return targetsChanged;
    }

    /** Returns the unmodifiable list of class names retransformed during the reload. */
    public List<String> getRetransformedClasses() {
        return retransformedClasses;
    }

    /** Returns the failure message when {@link #isSuccess()} is {@code false}, or {@code null}. */
    public String getErrorMessage() {
        return errorMessage;
    }
}