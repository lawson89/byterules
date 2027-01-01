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

    /** Strict loopback address ({@code 127.0.0.1}) used for binding the UDP listener socket. */
    public static final String LOOPBACK_HOST = "127.0.0.1";
    private static final int RECEIVE_BUFFER_BYTES = 16384;
    private static final int DEFAULT_QUEUE_CAPACITY = 10000;

    private final AuditEventJsonParser parser;
    private final ArrayBlockingQueue<ReceivedAuditEvent> queue;
    private final AtomicLong sequenceCounter = new AtomicLong(0L);
    private final AtomicLong receivedCount = new AtomicLong(0L);
    private final AtomicLong droppedCount = new AtomicLong(0L);
    private final AtomicLong malformedCount = new AtomicLong(0L);

    private int configuredPort;
    private volatile boolean running;
    private volatile DatagramSocket socket;
    private Thread receiverThread;

    /**
     * Creates a loopback UDP receiver for {@code port} using default queue capacity and parser.
     *
     * @param port UDP port to bind ({@code 0} requests an ephemeral port)
     */
    public UdpAuditReceiver(int port) {
        this(port, DEFAULT_QUEUE_CAPACITY, new AuditEventJsonParser());
    }

    /**
     * Creates a loopback UDP receiver with explicit queue capacity and JSON parser.
     *
     * @param port UDP port to bind ({@code 0} requests an ephemeral port)
     * @param queueCapacity bounded queue capacity (must be positive)
     * @param parser JSON envelope parser
     */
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

    /**
     * Binds strictly to {@code 127.0.0.1} on the configured port and starts the receiver thread.
     *
     * @throws IOException if binding the UDP socket fails
     */
    public synchronized void start() throws IOException {
        start(this.configuredPort);
    }

    /**
     * Binds strictly to {@code 127.0.0.1:port} and starts the daemon receiver thread.
     *
     * @param port UDP port to bind ({@code 0} requests an ephemeral port)
     * @throws IOException if binding the UDP socket fails
     */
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
        Thread thread = new Thread(() -> runReceiveLoop(boundSocket), "byterules-studio-udp-receiver");
        thread.setDaemon(true);
        this.receiverThread = thread;
        thread.start();
    }

    /** Stops the receiver thread and closes the bound UDP socket. */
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

    /**
     * Stops the current listener and rebinds strictly to {@code 127.0.0.1:newPort}.
     *
     * @param newPort replacement UDP port
     * @throws IOException if binding the new port fails
     */
    public synchronized void rebind(int newPort) throws IOException {
        stop();
        start(newPort);
    }

    /** {@inheritDoc} */
    @Override
    public void close() {
        stop();
    }

    /**
     * Drains up to {@code maxElements} queued events into {@code target}.
     *
     * @param target destination collection
     * @param maxElements maximum number of events to drain
     * @return the number of drained events
     */
    public int drainTo(Collection<? super ReceivedAuditEvent> target, int maxElements) {
        Objects.requireNonNull(target, "target must not be null");
        if (maxElements <= 0) {
            return 0;
        }
        return queue.drainTo(target, maxElements);
    }

    /** Returns {@code true} if the receiver socket is bound and actively receiving. */
    public boolean isRunning() {
        return running;
    }

    /** Returns the bound local UDP port, or {@code -1} when not running. */
    public synchronized int getBoundPort() {
        if (socket == null || socket.isClosed()) {
            return -1;
        }
        return socket.getLocalPort();
    }

    /** Returns the total number of valid audit envelopes received. */
    public long getReceivedCount() {
        return receivedCount.get();
    }

    /** Returns the total number of valid events dropped because the queue was full. */
    public long getDroppedCount() {
        return droppedCount.get();
    }

    /** Returns the total number of malformed datagrams ignored. */
    public long getMalformedCount() {
        return malformedCount.get();
    }

    private void runReceiveLoop(DatagramSocket activeSocket) {
        byte[] buffer = new byte[RECEIVE_BUFFER_BYTES];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);

        while (running && activeSocket != null && !activeSocket.isClosed()) {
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
