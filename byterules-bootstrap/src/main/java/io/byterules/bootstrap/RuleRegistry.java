package io.byterules.bootstrap;

import java.util.Collections;
import java.util.List;

/**
 * Immutable target-to-handler lookup contract atomically swapped into {@link RuleDispatcher}
 * when rules are loaded or reloaded.
 */
public interface RuleRegistry {

    List<RuleHandler> resolveHandlers(String targetKey, InvocationContext ctx);

    default boolean supportsContextFreeResolution() {
        return false;
    }

    default List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass, Object self) {
        return resolveHandlers(
                targetKey,
                new InvocationContext(targetKey, targetClass, self, null, null, null, null));
    }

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
    public List<RuleHandler> resolveHandlers(String targetKey, InvocationContext ctx) {
        return Collections.emptyList();
    }

    @Override
    public boolean supportsContextFreeResolution() {
        return true;
    }

    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass, Object self) {
        return Collections.emptyList();
    }

    @Override
    public boolean isEmpty() {
        return true;
    }
}
