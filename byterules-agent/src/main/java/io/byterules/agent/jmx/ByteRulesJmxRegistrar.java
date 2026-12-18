package io.byterules.agent.jmx;

import io.byterules.agent.runtime.DynamicRuleManager;
import io.byterules.agent.runtime.ReloadResult;

import java.util.Objects;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class ByteRulesJmxRegistrar {

    public static final String OBJECT_NAME = "io.byterules:type=Agent";

    private static final Logger LOGGER = Logger.getLogger(ByteRulesJmxRegistrar.class.getName());
    private static final Object JMX_LOCK = new Object();

    private ByteRulesJmxRegistrar() {
    }

    public static void register(final DynamicRuleManager ruleManager) {
        Objects.requireNonNull(ruleManager, "ruleManager must not be null");
        register(OBJECT_NAME, ruleManager::reload);
    }

    public static void register(Supplier<ReloadResult> reloadAction) {
        register(OBJECT_NAME, reloadAction);
    }

    static void register(String objectName, Supplier<ReloadResult> reloadAction) {
        Objects.requireNonNull(objectName, "objectName must not be null");
        Objects.requireNonNull(reloadAction, "reloadAction must not be null");
        synchronized (JMX_LOCK) {
            try {
                JmxRegistrationDelegate.register(objectName, reloadAction);
            } catch (Throwable t) {
                LOGGER.log(
                        Level.WARNING,
                        "Unable to register ByteRules JMX MXBean '" + objectName + "'; continuing without JMX",
                        t);
            }
        }
    }

    public static void unregister() {
        unregister(OBJECT_NAME);
    }

    static void unregister(String objectName) {
        Objects.requireNonNull(objectName, "objectName must not be null");
        synchronized (JMX_LOCK) {
            try {
                JmxRegistrationDelegate.unregister(objectName);
            } catch (Throwable t) {
                LOGGER.log(
                        Level.WARNING,
                        "Unable to unregister ByteRules JMX MXBean '" + objectName + "'",
                        t);
            }
        }
    }
}
