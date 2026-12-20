package io.byterules.studio.audit;

import io.byterules.agent.audit.UdpAuditSink;
import io.byterules.bootstrap.AuditEvent;
import org.junit.jupiter.api.Test;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UdpAuditReceiverTest {

    @Test
    void receivesRealEventsFromUdpAuditSinkAndCountsMalformedPackets() throws Exception {
        try (UdpAuditReceiver receiver = new UdpAuditReceiver(0)) {
            receiver.start();
            assertTrue(receiver.isRunning());
            int boundPort = receiver.getBoundPort();
            assertTrue(boundPort > 0);

            try (UdpAuditSink sink = new UdpAuditSink(boundPort, "studio-it")) {
                sink.start();
                AuditEvent event = new AuditEvent(
                        Instant.parse("2026-12-19T20:30:00Z"),
                        "jvm-security",
                        "block-exec",
                        "BLOCK",
                        "java.lang.ProcessBuilder.start()",
                        "mallory",
                        "Blocked process launch");
                sink.audit(event);

                List<ReceivedAuditEvent> drained = drainWithTimeout(receiver, 1, 3000L);
                assertEquals(1, drained.size());
                ReceivedAuditEvent received = drained.get(0);
                assertEquals("studio-it", received.getAppName());
                assertEquals("BLOCK", received.getAction());
                assertEquals("jvm-security:block-exec", received.getQualifiedRuleId());
                assertEquals("mallory", received.getUser());
                assertEquals("Blocked process launch", received.getMessage());
            }

            try (DatagramSocket sender = new DatagramSocket()) {
                byte[] garbage = "not-valid-json".getBytes(StandardCharsets.UTF_8);
                DatagramPacket packet = new DatagramPacket(
                        garbage,
                        garbage.length,
                        InetAddress.getByName(UdpAuditReceiver.LOOPBACK_HOST),
                        boundPort);
                sender.send(packet);
            }

            long deadline = System.currentTimeMillis() + 2000L;
            while (receiver.getMalformedCount() < 1L && System.currentTimeMillis() < deadline) {
                Thread.sleep(15L);
            }
            assertEquals(1L, receiver.getMalformedCount());
            assertEquals(1L, receiver.getReceivedCount());
            assertTrue(receiver.isRunning());

            receiver.rebind(0);
            assertTrue(receiver.isRunning());
            assertTrue(receiver.getBoundPort() > 0);

            receiver.stop();
            assertFalse(receiver.isRunning());
        }
    }

    private static List<ReceivedAuditEvent> drainWithTimeout(
            UdpAuditReceiver receiver,
            int expectedCount,
            long timeoutMillis) throws InterruptedException {
        List<ReceivedAuditEvent> collected = new ArrayList<>();
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (collected.size() < expectedCount && System.currentTimeMillis() < deadline) {
            receiver.drainTo(collected, expectedCount - collected.size());
            if (collected.size() < expectedCount) {
                Thread.sleep(15L);
            }
        }
        return collected;
    }
}
