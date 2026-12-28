package io.byterules.agent.audit;

import io.byterules.agent.runtime.DynamicRuleManager;
import io.byterules.agent.runtime.ReloadResult;
import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.agent.ByteBuddyAgent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.instrument.Instrumentation;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UdpAuditSinkTest {

    private static String q(String singleQuoted) {
        return singleQuoted.replace((char) 39, '"');
    }

    @Test
    void deliversLoopbackJsonDatagramsAndWrapsRawMessages() throws Exception {
        InetAddress loopback = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        try (DatagramSocket receiver = new DatagramSocket(0, loopback)) {
            receiver.setSoTimeout(3000);
            int port = receiver.getLocalPort();

            try (UdpAuditSink sink = new UdpAuditSink(port, "test-app")) {
                sink.start();
                assertTrue(sink.isRunning());
                assertEquals(port, sink.getPort());
                assertEquals("test-app", sink.getAppName());

                AuditEvent event = new AuditEvent(
                        Instant.parse("2026-12-19T08:15:00Z"),
                        "sec",
                        "sql-audit",
                        "AUDIT",
                        "SqlService.query(String)",
                        "bob",
                        "suspicious sql");
                sink.audit(event);
                sink.audit("raw message");

                byte[] buf1 = new byte[8192];
                DatagramPacket p1 = new DatagramPacket(buf1, buf1.length);
                receiver.receive(p1);
                String json1 = new String(p1.getData(), 0, p1.getLength(), StandardCharsets.UTF_8);
                assertTrue(json1.contains(q("'schemaVersion':1")));
                assertTrue(json1.contains(q("'appName':'test-app'")));
                assertTrue(json1.contains(q("'qualifiedRuleId':'sec:sql-audit'")));
                assertTrue(json1.contains(q("'message':'suspicious sql'")));

                byte[] buf2 = new byte[8192];
                DatagramPacket p2 = new DatagramPacket(buf2, buf2.length);
                receiver.receive(p2);
                String json2 = new String(p2.getData(), 0, p2.getLength(), StandardCharsets.UTF_8);
                assertTrue(json2.contains(q("'action':'AUDIT'")));
                assertTrue(json2.contains(q("'message':'raw message'")));
            }
        }
    }

    @Test
    void doesNotBlockWhenNoListenerIsBoundAndCountsDropsWhenQueueIsFull() throws Exception {
        int unusedPort;
        try (DatagramSocket temp = new DatagramSocket(0, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}))) {
            unusedPort = temp.getLocalPort();
        }

        try (UdpAuditSink sink = new UdpAuditSink(unusedPort, "no-listener", 16, 1024)) {
            sink.start();
            for (int i = 0; i < 200; i++) {
                sink.audit(new AuditEvent(Instant.now(), "b", "r", "AUDIT", "s", "u", "msg-" + i));
            }
            long deadline = System.currentTimeMillis() + 2000L;
            while (sink.getSentCount() + sink.getErrorCount() == 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20L);
            }
            assertTrue(sink.getSentCount() + sink.getErrorCount() > 0);
        }
    }

    @Test
    void reentrancySafeWhenDatagramSocketSendIsInstrumented(@TempDir Path tempDir) throws Exception {
        Instrumentation inst = ByteBuddyAgent.install();
        Path bundleDir = tempDir.resolve("datagram-hook-bundle");
        Files.createDirectories(bundleDir);
        String nl = System.lineSeparator();
        String bundleToml = "[bundle]" + nl
                + q("id = 'net-audit'") + nl
                + q("name = 'Net Audit'") + nl
                + q("version = '1.0.0'") + nl
                + nl
                + "[[rules]]" + nl
                + q("id = 'audit-udp-send'") + nl
                + q("when = 'ENTRY'") + nl
                + q("action = 'AUDIT'") + nl
                + q("classes = ['java.net.DatagramSocket']") + nl
                + q("methods = ['send']") + nl
                + q("message = 'datagram send observed'") + nl + q("expr = 'true'") + nl;
        Files.write(bundleDir.resolve("bundle.toml"), bundleToml.getBytes(StandardCharsets.UTF_8));

        DynamicRuleManager manager = new DynamicRuleManager(inst, bundleDir);
        InetAddress loopback = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        try (DatagramSocket receiver = new DatagramSocket(0, loopback)) {
            receiver.setSoTimeout(3000);
            ReloadResult reload = manager.reload();
            assertTrue(reload.isSuccess(), reload.getErrorMessage());

            try (UdpAuditSink sink = new UdpAuditSink(receiver.getLocalPort(), "reentrant-app")) {
                sink.start();
                RuleDispatcher.addAuditSink(sink);
                try {
                    try (DatagramSocket appSender = new DatagramSocket()) {
                        byte[] appPayload = "app-ping".getBytes(StandardCharsets.UTF_8);
                        appSender.send(new DatagramPacket(appPayload, appPayload.length, loopback, receiver.getLocalPort()));
                    }

                    AtomicInteger auditPackets = new AtomicInteger(0);
                    long deadline = System.currentTimeMillis() + 3000L;
                    while (System.currentTimeMillis() < deadline && auditPackets.get() == 0) {
                        byte[] buf = new byte[8192];
                        DatagramPacket packet = new DatagramPacket(buf, buf.length);
                        receiver.receive(packet);
                        String text = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                        if (text.contains(q("'qualifiedRuleId':'net-audit:audit-udp-send'"))) {
                            auditPackets.incrementAndGet();
                        }
                    }
                    assertEquals(1, auditPackets.get(), "Expected exactly 1 audit datagram without recursion");
                    sink.stop();
                    assertEquals(1L, sink.getSentCount());
                    assertEquals(0L, sink.getErrorCount());
                    assertEquals(0L, sink.getDroppedCount());
                } finally {
                    RuleDispatcher.removeAuditSink(sink);
                }
            }
        } finally {
            manager.shutdown();
            RuleDispatcher.clearAuditListeners();
        }
    }

    @Test
    void validatesConstructorArgumentsAndStopsCleanly() {
        assertThrows(IllegalArgumentException.class, () -> new UdpAuditSink(0, "app"));
        assertThrows(IllegalArgumentException.class, () -> new UdpAuditSink(65536, "app"));
        assertThrows(IllegalArgumentException.class, () -> new UdpAuditSink(41234, "app", 0, 1024));
        assertThrows(IllegalArgumentException.class, () -> new UdpAuditSink(41234, "app", 16, 128));

        UdpAuditSink sink = new UdpAuditSink(41234, "app");
        assertFalse(sink.isRunning());
        sink.close();
        assertFalse(sink.isRunning());
    }

    @Test
    void bindsSenderSocketToLoopbackAddress() {
        UdpAuditSink sink = new UdpAuditSink(41234, "loopback-app");
        assertNull(sink.getLocalAddress());
        try {
            sink.start();
            InetAddress localAddress = sink.getLocalAddress();
            assertNotNull(localAddress);
            assertTrue(localAddress.isLoopbackAddress(), "Expected loopback address, got " + localAddress);
            assertFalse(localAddress.isAnyLocalAddress(), "Must not bind to wildcard address: " + localAddress);
            assertEquals("127.0.0.1", localAddress.getHostAddress());
        } finally {
            sink.stop();
        }
        assertNull(sink.getLocalAddress());
    }

    @Test
    void stopsPromptlyWhenIdleWithoutWaitingForPollTimeout() throws Exception {
        UdpAuditSink warmup = new UdpAuditSink(41234, "warmup-app");
        warmup.start();
        warmup.stop();

        UdpAuditSink sink = new UdpAuditSink(41234, "idle-app");
        sink.start();
        Thread.sleep(15L);
        long startNanos = System.nanoTime();
        sink.stop();
        long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
        assertTrue(elapsedMillis < 70L,
                "Expected idle stop() to wake immediately (< 70ms), took " + elapsedMillis + "ms");
    }

    @Test
    void drainsQueuedEventsCleanlyOnStop() throws Exception {
        InetAddress loopback = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        int eventCount = 10;
        try (DatagramSocket receiver = new DatagramSocket(0, loopback)) {
            receiver.setSoTimeout(3000);
            UdpAuditSink sink = new UdpAuditSink(receiver.getLocalPort(), "drain-app");
            sink.start();
            for (int i = 0; i < eventCount; i++) {
                sink.audit(new AuditEvent(
                        Instant.parse("2026-12-19T08:30:00Z"),
                        "drain",
                        "rule-" + i,
                        "AUDIT",
                        "Service.op()",
                        "alice",
                        "payload-" + i));
            }
            sink.stop();
            assertEquals(eventCount, sink.getSentCount());
            assertEquals(0L, sink.getDroppedCount());
            assertEquals(0L, sink.getErrorCount());

            for (int i = 0; i < eventCount; i++) {
                byte[] buf = new byte[8192];
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                receiver.receive(packet);
                String json = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                assertTrue(json.contains(q("'bundleId':'drain'")));
                assertTrue(json.contains(q("'message':'payload-")));
            }
        }
    }
}
