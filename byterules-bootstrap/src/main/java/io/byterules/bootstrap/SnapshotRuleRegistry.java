package io.byterules.bootstrap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class SnapshotRuleRegistry implements RuleRegistry {

    static final RuleRegistry EMPTY = new EmptyRuleRegistry();

    private final Map<String, List<RuleHandler>> handlersByKey;

    private SnapshotRuleRegistry(Map<String, List<RuleHandler>> handlersByKey) {
        this.handlersByKey = handlersByKey;
    }

    static RuleRegistry fromMap(Map<String, List<RuleHandler>> source) {
        if (source == null || source.isEmpty()) {
            return EMPTY;
        }
        Map<String, List<RuleHandler>> copy = new HashMap<String, List<RuleHandler>>();
        for (Map.Entry<String, List<RuleHandler>> entry : source.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "RuleRegistry target key must not be null");
            List<RuleHandler> handlers = entry.getValue();
            if (handlers == null || handlers.isEmpty()) {
                continue;
            }
            List<RuleHandler> handlerCopy = new ArrayList<RuleHandler>(handlers.size());
            for (RuleHandler handler : handlers) {
                handlerCopy.add(Objects.requireNonNull(handler, "RuleHandler must not be null"));
            }
            copy.put(key, Collections.unmodifiableList(handlerCopy));
        }
        if (copy.isEmpty()) {
            return EMPTY;
        }
        return new SnapshotRuleRegistry(Collections.unmodifiableMap(copy));
    }

    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, InvocationContext ctx) {
        if (targetKey == null) {
            return Collections.emptyList();
        }
        List<RuleHandler> handlers = handlersByKey.get(targetKey);
        if (handlers == null) {
            return Collections.emptyList();
        }
        return handlers;
    }

    @Override
    public boolean isEmpty() {
        return handlersByKey.isEmpty();
    }

    private static final class EmptyRuleRegistry implements RuleRegistry {

        @Override
        public List<RuleHandler> resolveHandlers(String targetKey, InvocationContext ctx) {
            return Collections.emptyList();
        }

        @Override
        public boolean isEmpty() {
            return true;
        }
    }
}
