package io.byterules.agent.jmx;

import io.byterules.bootstrap.AgentStatus;
import io.byterules.bootstrap.BundleStatus;
import io.byterules.bootstrap.ByteRulesStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.management.JMX;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.management.ReflectionException;
import javax.management.openmbean.CompositeData;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ByteRulesJmxTest {

    @AfterEach
    void cleanup() {
        ByteRulesJmxRegistrar.unregister();
        ByteRulesStatus.reset();
    }

    @Test
    void registersReadOnlyMxBeanExposesCompositeDataAndSupportsReregistration() throws Exception {
        BundleStatus bundle = new BundleStatus(
                "io.byterules.sec",
                "Security Core",
                "1.0.0",
                "Core security policies",
                "security",
                Arrays.asList("auth", "runtime"),
                true,
                3);
        ByteRulesStatus.update(new AgentStatus(
                true,
                Collections.singletonList(bundle),
                1,
                3,
                2L,
                1000L,
                true,
                null));

        ByteRulesJmxRegistrar.register();

        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        ObjectName objectName = new ObjectName(ByteRulesJmxRegistrar.OBJECT_NAME);
        assertTrue(server.isRegistered(objectName));

        assertEquals(0, server.getMBeanInfo(objectName).getOperations().length);
        assertThrows(ReflectionException.class, () -> server.invoke(objectName, "reload", null, null));

        assertEquals(Boolean.TRUE, server.getAttribute(objectName, "Active"));
        assertEquals(1, server.getAttribute(objectName, "ActiveBundleCount"));
        assertEquals(3, server.getAttribute(objectName, "ActiveRuleCount"));
        assertEquals(2L, server.getAttribute(objectName, "RetransformationCount"));
        assertEquals(1000L, server.getAttribute(objectName, "LastReloadEpochMillis"));
        assertEquals(Boolean.TRUE, server.getAttribute(objectName, "LastReloadSuccess"));
        assertNull(server.getAttribute(objectName, "LastReloadError"));

        CompositeData[] compositeBundles = (CompositeData[]) server.getAttribute(objectName, "Bundles");
        assertEquals(1, compositeBundles.length);
        CompositeData item = compositeBundles[0];
        assertEquals("io.byterules.sec", item.get("id"));
        assertEquals("Security Core", item.get("name"));
        assertEquals("1.0.0", item.get("version"));
        assertEquals("Core security policies", item.get("description"));
        assertEquals("security", item.get("category"));
        assertArrayEquals(new String[]{"auth", "runtime"}, (String[]) item.get("tags"));
        assertEquals(Boolean.TRUE, item.get("enabled"));
        assertEquals(3, item.get("ruleCount"));

        ByteRulesAgentMXBean proxy = JMX.newMXBeanProxy(server, objectName, ByteRulesAgentMXBean.class);
        assertTrue(proxy.isActive());
        assertEquals(1, proxy.getBundles().size());
        assertEquals("io.byterules.sec", proxy.getBundles().get(0).getId());

        // Re-registration over an existing ObjectName succeeds cleanly
        ByteRulesJmxRegistrar.register();
        assertTrue(server.isRegistered(objectName));

        // Defensive handling of invalid ObjectName must not throw
        ByteRulesJmxRegistrar.register("invalid-object-name");
        ByteRulesJmxRegistrar.unregister("invalid-object-name");

        ByteRulesJmxRegistrar.unregister();
        assertFalse(server.isRegistered(objectName));
    }
}
