package io.byterules.bootstrap;

import java.util.concurrent.atomic.LongAdder;

final class RuntimeMetrics {

    private static final LongAdder EVALUATED = new LongAdder();
    private static final LongAdder AUDITED = new LongAdder();
    private static final LongAdder BLOCKED = new LongAdder();
    private static final LongAdder INJECTED = new LongAdder();
    private static final LongAdder RULE_ERRORS = new LongAdder();

    private RuntimeMetrics() {
    }

    static void recordEvaluated() {
        EVALUATED.increment();
    }

    static void recordAudited() {
        AUDITED.increment();
    }

    static void recordBlocked() {
        BLOCKED.increment();
    }

    static void recordInjected() {
        INJECTED.increment();
    }

    static void recordRuleError() {
        RULE_ERRORS.increment();
    }

    static long evaluatedCount() {
        return EVALUATED.sum();
    }

    static long auditCount() {
        return AUDITED.sum();
    }

    static long blockedCount() {
        return BLOCKED.sum();
    }

    static long injectedCount() {
        return INJECTED.sum();
    }

    static long ruleErrorCount() {
        return RULE_ERRORS.sum();
    }

    static void reset() {
        EVALUATED.reset();
        AUDITED.reset();
        BLOCKED.reset();
        INJECTED.reset();
        RULE_ERRORS.reset();
    }
}