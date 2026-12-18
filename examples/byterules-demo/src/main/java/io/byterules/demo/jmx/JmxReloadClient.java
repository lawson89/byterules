package io.byterules.demo.jmx;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.lang.management.ManagementFactory;
import java.util.Objects;

public final class JmxReloadClient {

    public static final String AGENT_OBJECT_NAME = "io.byterules:type=Agent";

    public ReloadTriggerResult triggerReload() {
        try {
            MBeanServer server = ManagementFactory.getPlatformMBeanServer();
            ObjectName objectName = new ObjectName(AGENT_OBJECT_NAME);
            if (!server.isRegistered(objectName)) {
                return new ReloadTriggerResult(
                        false,
                        false,
                        "JMX MBean '" + AGENT_OBJECT_NAME + "' is not registered (agent not attached).");
            }
            Object result = server.invoke(objectName, "reload", new Object[0], new String[0]);
            String message;
            if (result == null) {
                message = "Reload invoked.";
            } else {
                message = result.toString();
            }
            boolean success = !message.startsWith("Reload failed");
            return new ReloadTriggerResult(true, success, message);
        } catch (Exception e) {
            return new ReloadTriggerResult(true, false, "JMX reload error: " + e.getMessage());
        }
    }

    public static final class ReloadTriggerResult {

        private final boolean registered;
        private final boolean success;
        private final String message;

        public ReloadTriggerResult(boolean registered, boolean success, String message) {
            this.registered = registered;
            this.success = success;
            this.message = Objects.requireNonNull(message, "message must not be null");
        }

        public boolean isRegistered() {
            return registered;
        }

        public boolean isSuccess() {
            return success;
        }

        public String getMessage() {
            return message;
        }
    }
}
