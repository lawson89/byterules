package io.byterules.bootstrap;

import java.util.Collections;
import java.util.List;

/**
 * Immutable target-to-handler lookup contract atomically swapped into {@link RuleDispatcher}
 * when rules are loaded or reloaded.
 */
@FunctionalInterface
public interface RuleRegistry {

    List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass, Object self);

    default boolean isEmpty() {
        return false;
    }

    static RuleRegistry empty() {
        return EmptyRuleRegistry.INSTANCE;
    }
}

final class EmptyRuleRegistry implements RuleRegistry {

    static final RuleRegistry INSTANCE = new EmptyRuleRegistry();

    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass, Object self) {
        return Collections.emptyList();
    }

    @Override
    public boolean isEmpty() {
        return true;
    }
}
