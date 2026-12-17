package io.byterules.agent.runtime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ReloadResult {

    private final boolean success;
    private final int activeRuleCount;
    private final boolean targetsChanged;
    private final List<String> retransformedClasses;
    private final String errorMessage;

    private ReloadResult(
            boolean success,
            int activeRuleCount,
            boolean targetsChanged,
            List<String> retransformedClasses,
            String errorMessage) {
        this.success = success;
        this.activeRuleCount = activeRuleCount;
        this.targetsChanged = targetsChanged;
        if (retransformedClasses == null || retransformedClasses.isEmpty()) {
            this.retransformedClasses = Collections.emptyList();
        } else {
            this.retransformedClasses = Collections.unmodifiableList(new ArrayList<String>(retransformedClasses));
        }
        this.errorMessage = errorMessage;
    }

    public static ReloadResult success(
            int activeRuleCount,
            boolean targetsChanged,
            List<String> retransformedClasses) {
        return new ReloadResult(true, activeRuleCount, targetsChanged, retransformedClasses, null);
    }

    public static ReloadResult failure(int activeRuleCount, String errorMessage) {
        return new ReloadResult(false, activeRuleCount, false, Collections.<String>emptyList(), errorMessage);
    }

    public boolean isSuccess() {
        return success;
    }

    public int getActiveRuleCount() {
        return activeRuleCount;
    }

    public boolean isTargetsChanged() {
        return targetsChanged;
    }

    public List<String> getRetransformedClasses() {
        return retransformedClasses;
    }

    public String getErrorMessage() {
        return errorMessage;
    }
}
