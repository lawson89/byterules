package io.byterules.agent.jmx;

import io.byterules.agent.runtime.ReloadResult;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.lang.management.ManagementFactory;
import java.util.function.Supplier;

final class JmxRegistrationDelegate {

    private JmxRegistrationDelegate() {
    }

    static void register(String objectName, Supplier<ReloadResult> reloadAction) throws Exception {
        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        ObjectName name = new ObjectName(objectName);
        if (server.isRegistered(name)) {
            server.unregisterMBean(name);
        }
        server.registerMBean(new ByteRulesAgentMBeanImpl(reloadAction), name);
    }

    static void unregister(String objectName) throws Exception {
        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        ObjectName name = new ObjectName(objectName);
        if (server.isRegistered(name)) {
            server.unregisterMBean(name);
        }
    }
}
