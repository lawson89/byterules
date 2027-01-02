package io.byterules.agent.audit;

import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.bootstrap.RuleMetadata;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Non-blocking, strictly loopback ({@code 127.0.0.1}) UDP {@link AuditSink} that serializes
 * {@link AuditEvent}s to compact UTF-8 JSON on a single daemon sender thread fed by a bounded
 * {@link java.util.concurrent.ArrayBlockingQueue}.
 */
public final class UdpAuditSink implements AuditSink, AutoCloseable {

    /** Strict loopback host address used for all outbound audit datagrams. */
    public static final String LOOPBACK_HOST = "127.0.0.1";
    private static final int DEFAULT_QUEUE_CAPACITY = 1024;
    /** Default maximum serialized UDP datagram size in bytes. */
    public static final int DEFAULT_MAX_DATAGRAM_BYTES = AuditEventJsonSerializer.DEFAULT_MAX_BYTES;

    private static final Logger LOGGER = Logger.getLogger(UdpAuditSink.class.getName());
    private static final int MAX_APP_NAME_LENGTH = 128;

    private final int port;
    private final String appName;
    private final Long pid;
    private final int maxDatagramBytes;
    private final InetAddress loopbackAddress;
    final AsyncAuditWorker<AuditEvent> worker;
    private final AtomicLong sentCount = new AtomicLong(0L);

    private volatile DatagramSocket socket;

    /**
     * Creates a loopback UDP audit sink targeting {@code 127.0.0.1:port} with default queue capacity
     * and maximum datagram size.
     *
     * @param port destination UDP port ({@code 1..65535})
     * @param appName optional application name (falls back to {@code sun.java.command} or {@code "unknown"})
     */
    public UdpAuditSink(int port, String appName) {
        this(port, appName, DEFAULT_QUEUE_CAPACITY, DEFAULT_MAX_DATAGRAM_BYTES);
    }

    /**
     * Creates a loopback UDP audit sink targeting {@code 127.0.0.1:port}.
     *
     * @param port destination UDP port ({@code 1..65535})
     * @param appName optional application name (falls back to {@code sun.java.command} or {@code "unknown"})
     * @param queueCapacity bounded async queue capacity (must be positive)
     * @param maxDatagramBytes maximum serialized UTF-8 payload size (at least
     *     {@link AuditEventJsonSerializer#MIN_MAX_BYTES})
     */
    public UdpAuditSink(int port, String appName, int queueCapacity, int maxDatagramBytes) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("UDP port must be between 1 and 65535, got: " + port);
        }
        if (maxDatagramBytes < AuditEventJsonSerializer.MIN_MAX_BYTES) {
            throw new IllegalArgumentException(
                    "maxDatagramBytes must be at least " + AuditEventJsonSerializer.MIN_MAX_BYTES
                            + ", got: " + maxDatagramBytes);
        }
        this.port = port;
        this.appName = resolveAppName(appName);
        this.pid = resolvePid();
        this.maxDatagramBytes = maxDatagramBytes;
        this.loopbackAddress = resolveLoopbackAddress();
        this.worker = new AsyncAuditWorker<AuditEvent>(queueCapacity, "byterules-audit-udp-sender");
    }

    /**
     * Opens the loopback UDP socket inside {@link RuleDispatcher#runAsAgent(Runnable)} and starts
     * the background daemon sender thread. Safe to call when already running.
     */
    public synchronized void start() {
        if (worker.isRunning()) {
            return;
        }
        final DatagramSocket[] opened = new DatagramSocket[1];
        final SocketException[] openError = new SocketException[1];
        RuleDispatcher.runAsAgent(new Runnable() {
            @Override
            public void run() {
                try {
                    opened[0] = new DatagramSocket(0, loopbackAddress);
                } catch (SocketException ex) {
                    openError[0] = ex;
                }
            }
        });
        if (openError[0] != null) {
            throw new IllegalStateException("Failed to open UDP audit DatagramSocket", openError[0]);
        }
        this.socket = opened[0];
        worker.start(this::runSenderLoop);
    }

    /**
     * Stops accepting new events, briefly drains queued events, stops the sender thread, and closes
     * the UDP socket. Safe to call when already stopped.
     */
    public synchronized void stop() {
        if (!worker.stop()) {
            return;
        }
        closeSocket();
    }

    /** {@inheritDoc} */
    @Override
    public void close() {
        stop();
    }

    /** Returns {@code true} if the sender thread is active and accepting events. */
    public boolean isRunning() {
        return worker.isRunning();
    }

    /**
     * Wraps a plain message as an {@code AUDIT} {@link AuditEvent} and enqueues it without blocking.
     *
     * @param message the message to emit (ignored when {@code null} or stopped)
     */
    @Override
    public void audit(String message) {
        if (message == null || !worker.isRunning()) {
            return;
        }
        audit(new AuditEvent(Instant.now(), null, null, RuleMetadata.ACTION_AUDIT, "", "", message));
    }

    /**
     * Non-blockingly offers an event to the bounded queue, incrementing {@link #getDroppedCount()}
     * if full.
     *
     * @param event the event to emit (ignored when {@code null} or stopped)
     */
    @Override
    public void audit(AuditEvent event) {
        worker.offer(event);
    }

    /** Returns the configured destination loopback UDP port. */
    public int getPort() {
        return port;
    }

    InetAddress getLocalAddress() {
        DatagramSocket currentSocket = this.socket;
        if (currentSocket == null) {
            return null;
        }
        return currentSocket.getLocalAddress();
    }

    /** Returns the resolved application name included in serialized envelopes. */
    public String getAppName() {
        return appName;
    }

    /** Returns the total number of datagrams successfully sent. */
    public long getSentCount() {
        return sentCount.get();
    }

    /** Returns the total number of events dropped because the bounded queue was full. */
    public long getDroppedCount() {
        return worker.getDroppedCount();
    }

    /** Returns the total number of send or serialization errors encountered by the sender thread. */
    public long getErrorCount() {
        return worker.getErrorCount();
    }

    private void runSenderLoop() {
        while (worker.shouldContinue()) {
            AuditEvent event;
            try {
                event = worker.pollNext();
            } catch (InterruptedException ex) {
                if (worker.isForceStopped()) {
                    break;
                }
                continue;
            }
            if (event == null) {
                continue;
            }
            sendEvent(event);
        }
    }

    private void sendEvent(final AuditEvent event) {
        final DatagramSocket currentSocket = this.socket;
        if (currentSocket == null || currentSocket.isClosed()) {
            return;
        }
        RuleDispatcher.runAsAgent(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] payload = AuditEventJsonSerializer.serialize(event, pid, appName, maxDatagramBytes);
                    DatagramPacket packet = new DatagramPacket(payload, payload.length, loopbackAddress, port);
                    currentSocket.send(packet);
                    sentCount.incrementAndGet();
                } catch (IOException | RuntimeException ex) {
                    worker.incrementErrorCount();
                    LOGGER.log(Level.FINE, "Failed to send UDP audit event to 127.0.0.1:" + port, ex);
                }
            }
        });
    }

    private void closeSocket() {
        final DatagramSocket currentSocket = this.socket;
        this.socket = null;
        if (currentSocket != null) {
            RuleDispatcher.runAsAgent(new Runnable() {
                @Override
                public void run() {
                    currentSocket.close();
                }
            });
        }
    }

    private static InetAddress resolveLoopbackAddress() {
        try {
            return InetAddress.getByAddress(LOOPBACK_HOST, new byte[]{127, 0, 0, 1});
        } catch (UnknownHostException ex) {
            throw new IllegalStateException("Failed to resolve 127.0.0.1", ex);
        }
    }

    private static Long resolvePid() {
        try {
            String runtimeName = ManagementFactory.getRuntimeMXBean().getName();
            if (runtimeName != null) {
                int atIndex = runtimeName.indexOf('@');
                if (atIndex > 0) {
                    return Long.valueOf(Long.parseLong(runtimeName.substring(0, atIndex)));
                }
            }
        } catch (Throwable ignored) {
            // PID unavailable on this JVM/runtime
        }
        return null;
    }

    private static String resolveAppName(String explicitAppName) {
        if (explicitAppName != null) {
            String trimmed = explicitAppName.trim();
            if (!trimmed.isEmpty()) {
                return capLength(trimmed, MAX_APP_NAME_LENGTH);
            }
        }
        try {
            String cmd = System.getProperty("sun.java.command");
            if (cmd != null) {
                String trimmed = cmd.trim();
                if (!trimmed.isEmpty()) {
                    int ws = -1;
                    for (int i = 0; i < trimmed.length(); i++) {
                        if (Character.isWhitespace(trimmed.charAt(i))) {
                            ws = i;
                            break;
                        }
                    }
                    String token;
                    if (ws > 0) {
                        token = trimmed.substring(0, ws);
                    } else {
                        token = trimmed;
                    }
                    if (!token.isEmpty()) {
                        return capLength(token, MAX_APP_NAME_LENGTH);
                    }
                }
            }
        } catch (Throwable ignored) {
            // System property unavailable
        }
        return "unknown";
    }

    private static String capLength(String value, int maxLength) {
        if (value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}