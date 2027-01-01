package io.byterules.agent;

import io.byterules.agent.audit.AsyncStderrAuditSink;
import io.byterules.agent.config.RuleFiles;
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
import static org.junit.jupiter.api.Assertions.assertNotSame;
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
        AgentConfig kv = AgentConfig.parse("bundles=" + multiPath + ",reload=manual,pollMs=250");
        assertEquals(Arrays.asList(bundleA, bundleB), kv.getBundlePaths());
        assertEquals(ReloadPolicy.MANUAL, kv.getReloadPolicy());
        assertEquals(250L, kv.getPollMillis());

        AgentConfig reloadWatch = AgentConfig.parse("bundles=" + bundleA + ",reload=watch");
        assertEquals(ReloadPolicy.WATCH, reloadWatch.getReloadPolicy());

        AgentConfig reloadManual = AgentConfig.parse("bundles=" + bundleA + ",reload=manual");
        assertEquals(ReloadPolicy.MANUAL, reloadManual.getReloadPolicy());

        AgentConfig reloadNone = AgentConfig.parse("bundles=" + bundleA + ",reload=NONE");
        assertEquals(ReloadPolicy.NONE, reloadNone.getReloadPolicy());

        System.setProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY, multiPath);
        AgentConfig fromProp = AgentConfig.parse(null);
        assertEquals(Arrays.asList(bundleA, bundleB), fromProp.getBundlePaths());

        System.clearProperty(AgentConfig.BUNDLES_SYSTEM_PROPERTY);
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse(""));
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.parse("unknown=1"));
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
    void splitsBundlePathsForWindowsAndUnixSeparatorsWithoutBreakingDriveLetters() {
        assertEquals(
                Arrays.asList("C:\\bundles\\one", "D:\\bundles\\two"),
                RuleFiles.splitPathTokens(" C:\\bundles\\one ; ; D:\\bundles\\two ", ';'));
        assertEquals(
                Arrays.asList("/opt/bundles/one", "/opt/bundles/two"),
                RuleFiles.splitPathTokens(" /opt/bundles/one : : /opt/bundles/two ", ':'));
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

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=manual", inst);
        assertTrue(ByteRulesAgent.isInitialized());
        assertFalse(ByteRulesAgent.isWatchActive());
        assertEquals("true", System.getProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY));
        assertTrue(ByteRulesStatus.isActive());
        assertEquals("1.0.0", ByteRulesStatus.current().getBundles().get(0).getVersion());
        assertEquals("attached-v1", target.value());

        // Duplicate agentmain call reloads updated rules without re-initializing
        TestResources.copyTo("fixtures/agent/attach-v2.toml", manifest);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=manual", inst);
        assertEquals("attached-v2", target.value());
        assertEquals("1.0.1", ByteRulesStatus.current().getBundles().get(0).getVersion());

        ByteRulesAgent.shutdown();
        assertFalse(ByteRulesAgent.isInitialized());
        assertNull(System.getProperty(ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY));
        assertFalse(ByteRulesStatus.isActive());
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

        // Reject attempts to change bundlePaths, policy, or pollMs
        ByteRulesAgent.agentmain("bundles=" + otherBundleDir, inst);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch", inst);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",pollMs=500", inst);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none", inst);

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
    void auditUdpStreamsAlongsideCustomAuditSinkAndRespectsReloadPolicy(@TempDir Path tempDir) throws Exception {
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
        try (DatagramSocket receiverA = new DatagramSocket(0, loopback);
             DatagramSocket receiverB = new DatagramSocket(0, loopback)) {
            receiverA.setSoTimeout(3000);
            receiverB.setSoTimeout(3000);

            ByteRulesAgent.agentmain(
                    "bundles=" + bundleDir + ",reload=watch,auditUdpPort=" + receiverA.getLocalPort()
                            + ",auditAppName=agent-test-a",
                    inst);
            assertEquals(1, RuleDispatcher.getAuditListeners().size());

            TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
            target.value();

            byte[] bufA = new byte[8192];
            DatagramPacket pktA = new DatagramPacket(bufA, bufA.length);
            receiverA.receive(pktA);
            String jsonA = new String(pktA.getData(), 0, pktA.getLength(), StandardCharsets.UTF_8);
            assertTrue(jsonA.contains(jsonQuotes("'appName':'agent-test-a'")));
            assertTrue(jsonA.contains(jsonQuotes("'message':'target-audited'")));
            assertEquals(1, appSinkEvents.size());

            ByteRulesAgent.agentmain(
                    "bundles=" + bundleDir + ",reload=watch,auditUdpPort=" + receiverB.getLocalPort()
                            + ",auditAppName=agent-test-b",
                    inst);
            assertEquals(1, RuleDispatcher.getAuditListeners().size());
            target.value();

            byte[] bufB = new byte[8192];
            DatagramPacket pktB = new DatagramPacket(bufB, bufB.length);
            receiverB.receive(pktB);
            String jsonB = new String(pktB.getData(), 0, pktB.getLength(), StandardCharsets.UTF_8);
            assertTrue(jsonB.contains(jsonQuotes("'appName':'agent-test-b'")));

            ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch,auditUdpPort=off", inst);
            assertEquals(0, RuleDispatcher.getAuditListeners().size());

            ByteRulesAgent.shutdown();
            assertEquals(0, RuleDispatcher.getAuditListeners().size());

            ByteRulesAgent.agentmain(
                    "bundles=" + bundleDir + ",reload=manual,auditUdpPort=" + receiverA.getLocalPort()
                            + ",auditAppName=manual-app",
                    inst);
            ByteRulesAgent.agentmain(
                    "bundles=" + bundleDir + ",reload=manual,auditUdpPort=" + receiverB.getLocalPort(),
                    inst);
            ByteRulesAgent.agentmain(
                    "bundles=" + bundleDir + ",reload=manual,auditAppName=other-app",
                    inst);
            target.value();

            byte[] bufManual = new byte[8192];
            DatagramPacket pktManual = new DatagramPacket(bufManual, bufManual.length);
            receiverA.receive(pktManual);
            String jsonManual = new String(pktManual.getData(), 0, pktManual.getLength(), StandardCharsets.UTF_8);
            assertTrue(jsonManual.contains(jsonQuotes("'appName':'manual-app'")));
        }
    }

    @Test
    void emptyAgentArgsReloadsExistingBundlesUnderWatchPolicy(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("watch-empty-reattach");
        Files.createDirectories(bundleDir);
        Path manifest = TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));

        TestTargets.AgentAttachTarget target = new TestTargets.AgentAttachTarget();
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch", inst);
        assertTrue(ByteRulesAgent.isWatchActive());
        assertEquals("attached-v1", target.value());

        TestResources.copyTo("fixtures/agent/attach-v2.toml", manifest);
        ByteRulesAgent.agentmain("", inst);
        assertTrue(ByteRulesAgent.isWatchActive());
        assertEquals("attached-v2", target.value());
        assertEquals("1.0.1", ByteRulesStatus.current().getBundles().get(0).getVersion());
    }

    @Test
    void failedReconfigurePreservesPolicyWatcherAndUdpSink(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path validDir = tempDir.resolve("valid-watch");
        Files.createDirectories(validDir);
        TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                validDir.resolve("bundle.toml"));

        Path brokenDir = tempDir.resolve("broken-watch");
        Files.createDirectories(brokenDir);
        Files.write(brokenDir.resolve("bundle.toml"), "[bundle\nbroken = ".getBytes(StandardCharsets.UTF_8));

        InetAddress loopback = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        try (DatagramSocket receiver = new DatagramSocket(0, loopback)) {
            ByteRulesAgent.agentmain(
                    "bundles=" + validDir + ",reload=watch,auditUdpPort=" + receiver.getLocalPort()
                            + ",auditAppName=keep-app",
                    inst);
            assertTrue(ByteRulesAgent.isWatchActive());
            assertEquals(1, RuleDispatcher.getAuditListeners().size());

            ByteRulesAgent.agentmain(
                    "bundles=" + brokenDir + ",reload=none,auditUdpPort=off",
                    inst);

            assertTrue(ByteRulesAgent.isWatchActive());
            assertEquals(1, RuleDispatcher.getAuditListeners().size());
            assertEquals("1.0.0", ByteRulesStatus.current().getBundles().get(0).getVersion());
        }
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

        // Modifying bundle.toml alone must NOT trigger a reload until .reload is touched
        TestResources.copyTo("fixtures/agent/attach-v2.toml", manifest);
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
    void auditStderrInstallsAsyncByDefaultAndHotSwapsUnderWatchPolicy(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("bundle-stderr-watch");
        Files.createDirectories(bundleDir);
        TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));

        assertTrue(RuleDispatcher.isDefaultAuditSink());
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch", inst);

        AuditSink initialPrimary = RuleDispatcher.getAuditSink();
        assertTrue(initialPrimary instanceof AsyncStderrAuditSink);
        AsyncStderrAuditSink asyncSink = (AsyncStderrAuditSink) initialPrimary;
        assertTrue(asyncSink.isRunning());
        assertFalse(RuleDispatcher.isDefaultAuditSink());

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch,auditStderr=off", inst);
        assertFalse(asyncSink.isRunning());
        AuditSink offSink = RuleDispatcher.getAuditSink();
        assertFalse(offSink instanceof AsyncStderrAuditSink);
        assertFalse(RuleDispatcher.isDefaultAuditSink());

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch,auditStderr=sync", inst);
        assertTrue(RuleDispatcher.isDefaultAuditSink());

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch,auditStderr=async", inst);
        AuditSink reenabledPrimary = RuleDispatcher.getAuditSink();
        assertTrue(reenabledPrimary instanceof AsyncStderrAuditSink);
        assertNotSame(asyncSink, reenabledPrimary);
        assertTrue(((AsyncStderrAuditSink) reenabledPrimary).isRunning());

        ByteRulesAgent.shutdown();
        assertFalse(((AsyncStderrAuditSink) reenabledPrimary).isRunning());
        assertTrue(RuleDispatcher.isDefaultAuditSink());
    }

    @Test
    void auditStderrPreservesHostSinkInstalledBeforeOrAfterAttach(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("bundle-stderr-host-sink");
        Files.createDirectories(bundleDir);
        TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));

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
        assertTrue(RuleDispatcher.getAuditSink() instanceof AsyncStderrAuditSink);
        AsyncStderrAuditSink agentSink = (AsyncStderrAuditSink) RuleDispatcher.getAuditSink();
        assertTrue(agentSink.isRunning());

        AuditSink lateHostSink = new AuditSink() {
            @Override
            public void audit(String message) {
            }
        };
        RuleDispatcher.setAuditSink(lateHostSink);

        // Reconfiguring auditStderr under watch must stop the superseded AsyncStderrAuditSink
        // without clobbering the host sink installed after startup.
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=watch,auditStderr=off", inst);
        assertFalse(agentSink.isRunning());
        assertSame(lateHostSink, RuleDispatcher.getAuditSink());

        ByteRulesAgent.shutdown();
        assertSame(lateHostSink, RuleDispatcher.getAuditSink());
    }

    @Test
    void auditStderrRejectsChangesUnderManualAndNonePolicies(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("bundle-stderr-immutable");
        Files.createDirectories(bundleDir);
        TestResources.copyTo(
                "fixtures/agent/attach-v1.toml",
                bundleDir.resolve("bundle.toml"));

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=manual,auditStderr=async", inst);
        AuditSink manualSink = RuleDispatcher.getAuditSink();
        assertTrue(manualSink instanceof AsyncStderrAuditSink);
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=manual,auditStderr=off", inst);
        assertSame(manualSink, RuleDispatcher.getAuditSink());
        assertTrue(((AsyncStderrAuditSink) manualSink).isRunning());

        ByteRulesAgent.shutdown();
        assertTrue(RuleDispatcher.isDefaultAuditSink());

        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none,auditStderr=sync", inst);
        assertTrue(RuleDispatcher.isDefaultAuditSink());
        ByteRulesAgent.agentmain("bundles=" + bundleDir + ",reload=none,auditStderr=async", inst);
        assertTrue(RuleDispatcher.isDefaultAuditSink());
    }

    private static String jsonQuotes(String singleQuoted) {
        return singleQuoted.replace('\'', '"');
    }
}
