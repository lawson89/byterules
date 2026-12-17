package io.byterules.bootstrap;

import java.util.List;
import java.util.Map;

public interface RuleRegistry {

    List<RuleHandler> resolveHandlers(String targetKey, InvocationContext ctx);

    default boolean isEmpty() {
        return false;
    }

    static RuleRegistry empty() {
        return SnapshotRuleRegistry.EMPTY;
    }

    static RuleRegistry ofMap(Map<String, List<RuleHandler>> handlersByKey) {
        return SnapshotRuleRegistry.fromMap(handlersByKey);
    }
}
