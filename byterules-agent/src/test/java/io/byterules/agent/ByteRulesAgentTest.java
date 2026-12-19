package io.byterules.agent;

import io.byterules.agent.jmx.ByteRulesAgentMXBean;
import io.byterules.agent.jmx.ByteRulesJmxRegistrar;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.testtargets.TestTargets;
import net.bytebuddy.agent.ByteBuddyAgent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.management.JMX;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.io.File;
import java.lang.instrument.Instrumentation;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ByteRulesAgentTest {

    @AfterEach
    void cleanup() {
        ByteRulesAgent.shutdown();
        System.clearProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY);
        System.clearProperty(ByteRulesAgent.ACTIVE_SYSTEM_PROPERTY);
    }

    @Test
    void parsesAgentArgsBarePathsKeyValueAndSystemProperty(@TempDir Path tempDir) {
        Path bundleA = tempDir.resolve("bundle-a").toAbsolutePath().normalize();
        Path bundleB = tempDir.resolve("bundle-b").toAbsolutePath().normalize();

        AgentConfig bare = AgentConfig.parse(bundleA.toString());
        assertEquals(Collections.singletonList(bundleA), bare.getBundlePaths());
        assertEquals(ReloadPolicy.WATCH, bare.getReloadPolicy());
        assertTrue(bare.isWatchEnabled());
        assertTrue(bare.isJmxEnabled());
        assertEquals(150L, bare.getDebounceMillis());

        String multiPath = bundleA + File.pathSeparator + bundleB;
        AgentConfig kv = AgentConfig.parse("bundles=" + multiPath + ",watch=false,debounceMs=250");
        assertEquals(Arrays.asList(bundleA, bundleB), kv.getBundlePaths());
        assertEquals(ReloadPolicy.MANUAL, kv.getReloadPolicy());
        assertFalse(kv.isWatchEnabled());
        assertTrue(kv.isJmxEnabled());
        assertEquals(250L, kv.getDebounceMillis());

        AgentConfig watchTrue = AgentConfig.parse("bundles=" + bundleA + ",watch=TRUE");
        assertEquals(ReloadPolicy.WATCH, watchTrue.getReloadPolicy());
        assertTrue(watchTrue.isWatchEnabled());

        AgentConfig reloadWatch = AgentConfig.parse("bundles=" + bundleA + ",reload=watch");
        assertEquals(ReloadPolicy.WATCH, reloadWatch.getReloadPolicy());
        assertTrue(reloadWatch.isWatchEnabled());

        AgentConfig reloadManual = AgentConfig.parse("bundles=" + bundleA + ",reload=manual,jmx=false");
        assertEquals(ReloadPolicy.MANUAL, reloadManual.getReloadPolicy());
        assertFalse(reloadManual.isWatchEnabled());
        assertFalse(reloadManual.isJmxEnabled());

        AgentConfig reloadNone = AgentConfig.parse("bundles=" + bundleA + ",reload=NONE,jmx=TRUE");
        assertEquals(ReloadPolicy.NONE, reloadNone.getReloadPolicy());
        assertFalse(reloadNone.isWatchEnabled());
        assertTrue(reloadNone.isJmxEnabled());

        System.setProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY, multiPath);
        AgentConfig fromProp = AgentConfig.parse(null);
        assertEquals(Arrays.asList(bundleA, bundleB), fromProp.getBundlePaths());

        System.clearProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY);
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse(""));
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse("unknown=1"));
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse("rules=" + bundleA));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",reload=manual,watch=false"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",reload=auto"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",watch=yes"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",jmx=yes"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",jmx=1"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",debounceMs=0"));
    }

    @Test
    void agentmainInitializesGuardsDuplicatesAndShutsDown(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("attach-bundle");
        Files.createDirectories(bundleDir);
        Path manifest = TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));

        TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
        assertEquals("original", target.value());

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",watch=false", inst);
        assertTrue(ByteRulesAgent.isInitialized());
        assertFalse(ByteRulesAgent.isWatchActive());
        assertEquals("true", System.getProperty(ByteRulesAgent.ACTIVE_SYSTEM_PROPERTY));
        assertTrue(ByteRulesStatus.isActive());
        assertEquals("1.0.0", ByteRulesStatus.current().getBundles().get(0).getVersion());
        MBeanServer mbeanServer = ManagementFactory.getPlatformMBeanServer();
        ObjectName agentObjectName = new ObjectName(ByteRulesJmxRegistrar.OBJECT_NAME);
        assertTrue(mbeanServer.isRegistered(agentObjectName));
        assertEquals("attached-v1", target.value());

        // Duplicate agentmain call reloads updated rules without re-initializing
        TestResources.copyTo("fixtures/agent/attach-v2.toml", manifest);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",watch=false", inst);
        assertEquals("attached-v2", target.value());
        assertEquals("1.0.1", ByteRulesStatus.current().getBundles().get(0).getVersion());
        ByteRulesAgentMXBean proxy = JMX.newMXBeanProxy(mbeanServer, agentObjectName, ByteRulesAgentMXBean.class);
        assertEquals("1.0.1", proxy.getBundles().get(0).getVersion());

        ByteRulesAgent.shutdown();
        assertFalse(ByteRulesAgent.isInitialized());
        assertNull(System.getProperty(ByteRulesAgent.ACTIVE_SYSTEM_PROPERTY));
        assertFalse(ByteRulesStatus.isActive());
        assertFalse(mbeanServer.isRegistered(agentObjectName));
        assertEquals("original", target.value());
    }

    @Test
    void reloadNoneRejectsAllAgentmainReloadAndReconfiguration(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("bundle-v1");
        Path otherBundleDir = tempDir.resolve("bundle-other");
        Files.createDirectories(bundleDir);
        Files.createDirectories(otherBundleDir);
        Path manifest = TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));
        TestResources.copyTo(
                "fixtures/agent/attach-v2.toml",
                otherBundleDir.resolve("bundle.toml"));

        TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none", inst);
        assertFalse(ByteRulesAgent.isWatchActive());
        assertEquals("attached-v1", target.value());
        assertEquals("1.0.0", ByteRulesStatus.current().getBundles().get(0).getVersion());

        TestResources.copyTo("fixtures/agent/attach-v2.toml", manifest);

        // Same bundles, different bundles, policy switch, and empty args must all be rejected
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none", inst);
        ByteRulesAgent.agentmain("bundles=" + otherBundleDir, inst);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch", inst);
        ByteRulesAgent.agentmain("", inst);

        assertFalse(ByteRulesAgent.isWatchActive());
        assertEquals("attached-v1", target.value());
        assertEquals("1.0.0", ByteRulesStatus.current().getBundles().get(0).getVersion());
    }

    @Test
    void reloadManualAllowsSameBundleReloadButRejectsReconfiguration(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("bundle-manual");
        Path otherBundleDir = tempDir.resolve("bundle-other");
        Files.createDirectories(bundleDir);
        Files.createDirectories(otherBundleDir);
        Path manifest = TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));
        TestResources.copyTo(
                "fixtures/agent/attach-v2.toml",
                otherBundleDir.resolve("bundle.toml"));

        TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=manual", inst);
        assertFalse(ByteRulesAgent.isWatchActive());
        assertEquals("attached-v1", target.value());

        TestResources.copyTo("fixtures/agent/attach-v2.toml", manifest);

        // Reject attempts to change bundlePaths, policy, watch, or jmx
        ByteRulesAgent.agentmain("bundles=" + otherBundleDir, inst);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch", inst);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",watch=true", inst);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none", inst);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",jmx=false", inst);

        assertFalse(ByteRulesAgent.isWatchActive());
        assertEquals("attached-v1", target.value());
        assertEquals("1.0.0", ByteRulesStatus.current().getBundles().get(0).getVersion());

        // Same bundles with explicit reload=manual reloads cleanly
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=manual", inst);
        assertFalse(ByteRulesAgent.isWatchActive());
        assertEquals("attached-v2", target.value());
        assertEquals("1.0.1", ByteRulesStatus.current().getBundles().get(0).getVersion());

        // Revert on disk to v1 and reload via empty agentArgs (no policy/path change)
        TestResources.copyTo("fixtures/agent/attach-v1.toml", manifest);
        ByteRulesAgent.agentmain("", inst);
        assertFalse(ByteRulesAgent.isWatchActive());
        assertEquals("attached-v1", target.value());
        assertEquals("1.0.0", ByteRulesStatus.current().getBundles().get(0).getVersion());
    }

    @Test
    void jmxFalseSkipsMBeanRegistrationWhileKeepingAgentActive(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("bundle-no-jmx");
        Files.createDirectories(bundleDir);
        TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));

        TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none,jmx=false", inst);

        MBeanServer mbeanServer = ManagementFactory.getPlatformMBeanServer();
        ObjectName agentObjectName = new ObjectName(ByteRulesJmxRegistrar.OBJECT_NAME);
        assertFalse(mbeanServer.isRegistered(agentObjectName));
        assertTrue(ByteRulesAgent.isInitialized());
        assertTrue(ByteRulesStatus.isActive());
        assertEquals("attached-v1", target.value());
    }
}
