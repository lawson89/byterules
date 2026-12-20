package io.byterules.studio.audit;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.util.Collection;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Strictly loopback (127.0.0.1) UDP audit event receiver feeding a bounded queue for EDT draining.
 */
public final class UdpAuditReceiver implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(UdpAuditReceiver.class.getName());

    public static final String LOOPBACK_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 41234;
    public static final int RECEIVE_BUFFER_BYTES = 16384;
    public static final int DEFAULT_QUEUE_CAPACITY = 10000;

    private final AuditEventJsonParser parser;
    private final ArrayBlockingQueue<ReceivedAuditEvent> queue;
    private final AtomicLong sequenceCounter = new AtomicLong(0L);
    private final AtomicLong receivedCount = new AtomicLong(0L);
    private final AtomicLong droppedCount = new AtomicLong(0L);
    private final AtomicLong malformedCount = new AtomicLong(0L);

    private int configuredPort;
    private volatile boolean running;
    private DatagramSocket socket;
    private Thread receiverThread;

    public UdpAuditReceiver(int port) {
        this(port, DEFAULT_QUEUE_CAPACITY, new AuditEventJsonParser());
    }

    public UdpAuditReceiver(int port, int queueCapacity, AuditEventJsonParser parser) {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("UDP port must be between 0 and 65535, got: " + port);
        }
        if (queueCapacity <= 0) {
            throw new IllegalArgumentException("queueCapacity must be positive, got: " + queueCapacity);
        }
        this.configuredPort = port;
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
        this.parser = Objects.requireNonNull(parser, "parser must not be null");
    }

    public synchronized void start() throws IOException {
        start(this.configuredPort);
    }

    public synchronized void start(int port) throws IOException {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("UDP port must be between 0 and 65535, got: " + port);
        }
        if (running) {
            return;
        }
        this.configuredPort = port;

        InetAddress loopback = InetAddress.getByName(LOOPBACK_HOST);
        DatagramSocket boundSocket = new DatagramSocket(null);
        boundSocket.setReuseAddress(true);
        try {
            boundSocket.bind(new InetSocketAddress(loopback, port));
        } catch (IOException | RuntimeException ex) {
            boundSocket.close();
            throw ex;
        }

        this.socket = boundSocket;
        this.running = true;
        Thread thread = new Thread(this::runReceiveLoop, "byterules-studio-udp-receiver");
        thread.setDaemon(true);
        this.receiverThread = thread;
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        if (socket != null) {
            socket.close();
            socket = null;
        }
        Thread thread = receiverThread;
        receiverThread = null;
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(1500L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public synchronized void rebind(int newPort) throws IOException {
        stop();
        start(newPort);
    }

    @Override
    public void close() {
        stop();
    }

    public int drainTo(Collection<? super ReceivedAuditEvent> target, int maxElements) {
        Objects.requireNonNull(target, "target must not be null");
        if (maxElements <= 0) {
            return 0;
        }
        return queue.drainTo(target, maxElements);
    }

    public boolean isRunning() {
        return running;
    }

    public synchronized int getConfiguredPort() {
        return configuredPort;
    }

    public synchronized int getBoundPort() {
        if (socket == null || socket.isClosed()) {
            return -1;
        }
        return socket.getLocalPort();
    }

    public long getReceivedCount() {
        return receivedCount.get();
    }

    public long getDroppedCount() {
        return droppedCount.get();
    }

    public long getMalformedCount() {
        return malformedCount.get();
    }

    private void runReceiveLoop() {
        byte[] buffer = new byte[RECEIVE_BUFFER_BYTES];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);

        while (running) {
            DatagramSocket activeSocket = this.socket;
            if (activeSocket == null || activeSocket.isClosed()) {
                break;
            }
            try {
                packet.setData(buffer, 0, buffer.length);
                activeSocket.receive(packet);
                long seq = sequenceCounter.incrementAndGet();
                ReceivedAuditEvent event = parser.parse(
                        packet.getData(),
                        packet.getOffset(),
                        packet.getLength(),
                        seq);
                receivedCount.incrementAndGet();
                if (!queue.offer(event)) {
                    droppedCount.incrementAndGet();
                }
            } catch (AuditParseException ex) {
                malformedCount.incrementAndGet();
                LOGGER.log(Level.FINE, "Ignored malformed UDP audit packet: " + ex.getMessage());
            } catch (SocketException ex) {
                if (running) {
                    LOGGER.log(Level.WARNING, "UDP audit receiver socket error", ex);
                }
                break;
            } catch (IOException ex) {
                if (running) {
                    LOGGER.log(Level.WARNING, "UDP audit receiver I/O error", ex);
                }
            } catch (RuntimeException ex) {
                if (running) {
                    LOGGER.log(Level.WARNING, "Unexpected error in UDP audit receiver", ex);
                }
            }
        }
    }
}
