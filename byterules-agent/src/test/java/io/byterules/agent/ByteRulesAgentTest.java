package io.byterules.agent;

import io.byterules.agent.audit.AsyncStderrAuditSink;
import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.testtargets.TestTargets;
import net.bytebuddy.agent.ByteBuddyAgent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ByteRulesAgentTest {

    @AfterEach
    void cleanup() {
        ByteRulesAgent.shutdown();
        RuleDispatcher.setAuditSink(null);
        RuleDispatcher.clearAuditListeners();
        System.clearProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY);
        System.clearProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY);
    }

    @Test
    void parsesAgentArgsBarePathsKeyValueAndSystemProperty(@TempDir Path tempDir) {
        Path bundleA = tempDir.resolve("bundle-a").toAbsolutePath().normalize();
        Path bundleB = tempDir.resolve("bundle-b").toAbsolutePath().normalize();

        AgentConfig bare = AgentConfig.parse(bundleA.toString());
        assertEquals(Collections.singletonList(bundleA), bare.getBundlePaths());
        assertEquals(ReloadPolicy.WATCH, bare.getReloadPolicy());
        assertEquals(1000L, bare.getPollMillis());

        String multiPath = bundleA + File.pathSeparator + bundleB;
        AgentConfig kv = AgentConfig.parse("bundles=" + multiPath + ",reload=none,pollMs=250");
        assertEquals(Arrays.asList(bundleA, bundleB), kv.getBundlePaths());
        assertEquals(ReloadPolicy.NONE, kv.getReloadPolicy());
        assertEquals(250L, kv.getPollMillis());

        AgentConfig reloadWatch = AgentConfig.parse("bundles=" + bundleA + ",reload=watch");
        assertEquals(ReloadPolicy.WATCH, reloadWatch.getReloadPolicy());

        AgentConfig reloadNone = AgentConfig.parse("bundles=" + bundleA + ",reload=NONE");
        assertEquals(ReloadPolicy.NONE, reloadNone.getReloadPolicy());

        System.setProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY, multiPath);
        AgentConfig fromProp = AgentConfig.parse(null);
        assertEquals(Arrays.asList(bundleA, bundleB), fromProp.getBundlePaths());

        System.clearProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY);
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse(""));
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse("unknown=1"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",reload=manual"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",reload=auto"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",pollMs=0"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",pollMs=-5"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",pollMs=abc"));

        AgentConfig udpEnabled = AgentConfig.parse(
                "bundles=" + bundleA + ",auditUdpPort=41234,auditAppName=payments-api");
        assertTrue(udpEnabled.isAuditUdpEnabled());
        assertEquals(41234, udpEnabled.getAuditUdpPort());
        assertEquals("payments-api", udpEnabled.getAuditAppName());

        AgentConfig udpOff = AgentConfig.parse("bundles=" + bundleA + ",auditUdpPort=OFF");
        assertFalse(udpOff.isAuditUdpEnabled());
        assertEquals(AgentConfig.NO_AUDIT_UDP_PORT, udpOff.getAuditUdpPort());

        AgentConfig udpNone = AgentConfig.parse("bundles=" + bundleA + ",auditUdpPort=none");
        assertFalse(udpNone.isAuditUdpEnabled());

        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",auditUdpPort=0"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",auditUdpPort=65536"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",auditUdpPort=abc"));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",auditAppName=   "));

        assertEquals(AuditStderrMode.ASYNC, bare.getAuditStderrMode());
        assertEquals(AuditStderrMode.ASYNC,
                AgentConfig.parse("bundles=" + bundleA + ",auditStderr=async").getAuditStderrMode());
        assertEquals(AuditStderrMode.SYNC,
                AgentConfig.parse("bundles=" + bundleA + ",auditStderr=SYNC").getAuditStderrMode());
        assertEquals(AuditStderrMode.OFF,
                AgentConfig.parse("bundles=" + bundleA + ",auditStderr=off").getAuditStderrMode());
        assertEquals(AuditStderrMode.OFF,
                AgentConfig.parse("bundles=" + bundleA + ",auditStderr=NONE").getAuditStderrMode());
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",auditStderr="));
        assertThrows(IllegalArgumentException.class,
                () -> AgentConfig.parse("bundles=" + bundleA + ",auditStderr=stderr"));
    }

    @Test
    void agentmainInitializesIgnoresDuplicateAttachesAndShutsDown(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("attach-bundle");
        Path otherBundleDir = tempDir.resolve("other-bundle");
        Files.createDirectories(bundleDir);
        Files.createDirectories(otherBundleDir);
        Path manifest = TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));
        TestResources.copyTo(
                "fixtures/agent/attach-v2.toml",
                otherBundleDir.resolve("bundle.toml"));

        TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
        assertEquals("original", target.value());

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none,auditStderr=async", inst);
        assertTrue(ByteRulesAgent.isInitialized());
        assertFalse(ByteRulesAgent.isWatchActive());
        assertEquals("true", System.getProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY));
        assertTrue(ByteRulesStatus.isActive());
        assertEquals("1.0.0", ByteRulesStatus.current().getBundles().get(0).getVersion());
        assertEquals("attached-v1", target.value());
        AuditSink initialSink = RuleDispatcher.getAuditSink();
        assertTrue(initialSink instanceof AsyncStderrAuditSink);

        // Modify manifest on disk and invoke duplicate agentmain calls with varying args; all must be ignored
        TestResources.copyTo("fixtures/agent/attach-v2.toml", manifest);
        ByteRulesAgent.agentmain("", inst);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none", inst);
        ByteRulesAgent.agentmain("bundles=" + otherBundleDir + ",reload=watch,auditStderr=off,auditUdpPort=41234", inst);

        assertFalse(ByteRulesAgent.isWatchActive());
        assertEquals(0, RuleDispatcher.getAuditListeners().size());
        assertSame(initialSink, RuleDispatcher.getAuditSink());
        assertTrue(((AsyncStderrAuditSink) initialSink).isRunning());
        assertEquals("attached-v1", target.value());
        assertEquals("1.0.0", ByteRulesStatus.current().getBundles().get(0).getVersion());

        ByteRulesAgent.shutdown();
        assertFalse(ByteRulesAgent.isInitialized());
        assertFalse(((AsyncStderrAuditSink) initialSink).isRunning());
        assertNull(System.getProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY));
        assertFalse(ByteRulesStatus.isActive());
        assertEquals("original", target.value());
    }

    @Test
    void reloadWatchOnlyReloadsWhenReloadTriggerFileIsTouched(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("watch-trigger-bundle");
        Files.createDirectories(bundleDir);
        Path manifest = TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));

        TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch,pollMs=30", inst);
        assertTrue(ByteRulesAgent.isWatchActive());
        assertEquals("attached-v1", target.value());

        // Modifying bundle.toml alone or calling duplicate agentmain must NOT trigger a reload
        TestResources.copyTo("fixtures/agent/attach-v2.toml", manifest);
        ByteRulesAgent.agentmain("", inst);
        assertTrue(ByteRulesAgent.isWatchActive());
        assertEquals("attached-v1", target.value());
        assertEquals("1.0.0", ByteRulesStatus.current().getBundles().get(0).getVersion());

        // Touching .reload triggers hot-reload automatically
        Path trigger = bundleDir.resolve(".reload");
        Files.write(trigger, "1\n".getBytes(StandardCharsets.UTF_8));
        long deadline = System.currentTimeMillis() + 3000L;
        while (System.currentTimeMillis() < deadline && !"attached-v2".equals(target.value())) {
            Thread.sleep(25L);
        }
        assertEquals("attached-v2", target.value());
        assertEquals("1.0.1", ByteRulesStatus.current().getBundles().get(0).getVersion());
        assertTrue(Files.exists(trigger));
    }

    @Test
    void auditUdpStreamsAlongsideCustomAuditSink(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("bundle-udp");
        Files.createDirectories(bundleDir);
        String nl = System.lineSeparator();
        String manifest = "[bundle]" + nl
                + "id = " + '"' + "udp-test" + '"' + nl
                + "name = " + '"' + "UDP Test" + '"' + nl
                + "version = " + '"' + "1.0.0" + '"' + nl
                + nl
                + "[[rules]]" + nl
                + "id = " + '"' + "audit-target" + '"' + nl
                + "when = " + '"' + "EXIT" + '"' + nl
                + "action = " + '"' + "AUDIT" + '"' + nl
                + "classes = [" + '"' + "io.byterules.testtargets.TestTargets$AgentAttachTarget" + '"' + "]" + nl
                + "methods = [" + '"' + "value" + '"' + "]" + nl
                + "message = " + '"' + "target-audited" + '"' + nl + "expr = " + '"' + "true" + '"' + nl;
        Files.write(bundleDir.resolve("bundle.toml"), manifest.getBytes(StandardCharsets.UTF_8));

        List<AuditEvent> appSinkEvents = new ArrayList<>();
        RuleDispatcher.setAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
            }

            @Override
            public void audit(AuditEvent event) {
                appSinkEvents.add(event);
            }
        });

        InetAddress loopback = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        try (DatagramSocket receiver = new DatagramSocket(0, loopback)) {
            receiver.setSoTimeout(3000);

            ByteRulesAgent.agentmain(
                    "bundles=" + bundleDir + ",reload=watch,auditUdpPort=" + receiver.getLocalPort()
                            + ",auditAppName=agent-test-a",
                    inst);
            assertEquals(1, RuleDispatcher.getAuditListeners().size());

            TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
            target.value();

            byte[] buf = new byte[8192];
            DatagramPacket pkt = new DatagramPacket(buf, buf.length);
            receiver.receive(pkt);
            String json = new String(pkt.getData(), 0, pkt.getLength(), StandardCharsets.UTF_8);
            assertTrue(json.contains(jsonQuotes("'appName':'agent-test-a'")));
            assertTrue(json.contains(jsonQuotes("'message':'target-audited'")));
            assertEquals(1, appSinkEvents.size());

            ByteRulesAgent.shutdown();
            assertEquals(0, RuleDispatcher.getAuditListeners().size());
        }
    }

    @Test
    void auditStderrStartupModesAndHostSinkPrecedence(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("bundle-stderr-modes");
        Files.createDirectories(bundleDir);
        TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));

        assertTrue(RuleDispatcher.isDefaultAuditSink());
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none", inst);
        AuditSink asyncPrimary = RuleDispatcher.getAuditSink();
        assertTrue(asyncPrimary instanceof AsyncStderrAuditSink);
        assertTrue(((AsyncStderrAuditSink) asyncPrimary).isRunning());
        assertFalse(RuleDispatcher.isDefaultAuditSink());
        ByteRulesAgent.shutdown();
        assertFalse(((AsyncStderrAuditSink) asyncPrimary).isRunning());
        assertTrue(RuleDispatcher.isDefaultAuditSink());

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none,auditStderr=off", inst);
        AuditSink offSink = RuleDispatcher.getAuditSink();
        assertFalse(offSink instanceof AsyncStderrAuditSink);
        assertFalse(RuleDispatcher.isDefaultAuditSink());
        ByteRulesAgent.shutdown();
        assertTrue(RuleDispatcher.isDefaultAuditSink());

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none,auditStderr=sync", inst);
        assertTrue(RuleDispatcher.isDefaultAuditSink());
        ByteRulesAgent.shutdown();
        assertTrue(RuleDispatcher.isDefaultAuditSink());

        AuditSink preInstalledHostSink = new AuditSink() {
            @Override
            public void audit(String message) {
            }
        };
        RuleDispatcher.setAuditSink(preInstalledHostSink);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch,auditStderr=off", inst);
        assertSame(preInstalledHostSink, RuleDispatcher.getAuditSink());
        ByteRulesAgent.shutdown();
        assertSame(preInstalledHostSink, RuleDispatcher.getAuditSink());

        RuleDispatcher.setAuditSink(null);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch,auditStderr=async", inst);
        AsyncStderrAuditSink agentSink = (AsyncStderrAuditSink) RuleDispatcher.getAuditSink();
        assertTrue(agentSink.isRunning());
        AuditSink lateHostSink = new AuditSink() {
            @Override
            public void audit(String message) {
            }
        };
        RuleDispatcher.setAuditSink(lateHostSink);
        ByteRulesAgent.shutdown();
        assertFalse(agentSink.isRunning());
        assertSame(lateHostSink, RuleDispatcher.getAuditSink());
    }

    private static String jsonQuotes(String singleQuoted) {
        return singleQuoted.replace('\'', '"');
    }
}