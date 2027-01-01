package io.byterules.agent.audit;

import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.RuleDispatcher;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Non-blocking, bounded, batch-draining {@link AuditSink} that writes formatted audit output to a
 * {@link PrintStream} (typically {@link System#err}) on a single daemon background thread.
 *
 * <p>Callers enqueue raw {@link AuditEvent} instances or {@link String} messages without performing
 * string formatting or contending on the target stream monitor. When the bounded queue is full,
 * excess items are dropped without blocking and counted; throttled drop-summary warnings are
 * emitted on the writer thread (at most once every 5 seconds and on graceful shutdown drain).
 */
public final class AsyncStderrAuditSink implements AuditSink, AutoCloseable {

    /** Default bounded queue capacity for pending audit events and messages. */
    public static final int DEFAULT_QUEUE_CAPACITY = 4096;

    private static final int MAX_BATCH_SIZE = 64;
    private static final long POLL_TIMEOUT_MILLIS = 100L;
    private static final long STOP_DRAIN_MILLIS = 250L;
    private static final long FORCE_STOP_JOIN_MILLIS = 100L;
    private static final long DROP_WARNING_INTERVAL_NANOS = 5_000_000_000L;
    private static final String WRITER_THREAD_NAME = "byterules-audit-stderr-writer";

    private final PrintStream targetStream;
    private final ArrayBlockingQueue<Object> queue;
    final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean forceStop = new AtomicBoolean(false);
    private final AtomicLong writtenCount = new AtomicLong(0L);
    private final AtomicLong droppedCount = new AtomicLong(0L);
    private final AtomicLong errorCount = new AtomicLong(0L);
    private volatile Thread writerThread;

    private long lastReportedDroppedCount = 0L;
    private boolean hasReportedDrops = false;
    private long lastDropWarningNanos = 0L;

    /**
     * Creates a sink writing to {@link System#err} with {@value #DEFAULT_QUEUE_CAPACITY} queue
     * slots.
     */
    public AsyncStderrAuditSink() {
        this(DEFAULT_QUEUE_CAPACITY, System.err);
    }

    /**
     * Creates a sink writing to the given stream with the specified bounded queue capacity.
     *
     * @param queueCapacity maximum number of queued audit items (must be positive)
     * @param targetStream destination {@link PrintStream} (must not be {@code null})
     * @throws IllegalArgumentException if {@code queueCapacity <= 0} or {@code targetStream == null}
     */
    public AsyncStderrAuditSink(int queueCapacity, PrintStream targetStream) {
        if (queueCapacity <= 0) {
            throw new IllegalArgumentException(
                    "queueCapacity must be positive, got: " + queueCapacity);
        }
        if (targetStream == null) {
            throw new IllegalArgumentException("targetStream must not be null");
        }
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
        this.targetStream = targetStream;
    }

    /**
     * Starts the background daemon writer thread. Calling this method when already running is a
     * no-op.
     */
    public synchronized void start() {
        if (running.get()) {
            return;
        }
        forceStop.set(false);
        running.set(true);
        Thread thread = new Thread(this::runWriterLoop, WRITER_THREAD_NAME);
        thread.setDaemon(true);
        this.writerThread = thread;
        thread.start();
    }

    /**
     * Stops accepting new events and gracefully drains queued items for up to
     * {@value #STOP_DRAIN_MILLIS} milliseconds before forcing the writer thread to terminate.
     * Calling this method when already stopped is a no-op.
     */
    public synchronized void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        Thread thread = this.writerThread;
        if (thread != null) {
            if (queue.isEmpty()) {
                thread.interrupt();
            }
            try {
                thread.join(STOP_DRAIN_MILLIS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            if (thread.isAlive()) {
                forceStop.set(true);
                thread.interrupt();
                try {
                    thread.join(FORCE_STOP_JOIN_MILLIS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            this.writerThread = null;
        }
    }

    /**
     * Stops the background writer thread and drains pending audit items.
     */
    @Override
    public void close() {
        stop();
    }

    /**
     * Enqueues a raw message string without blocking. Messages are ignored if {@code null} or if
     * the sink is not running; drops are counted when the queue is full.
     *
     * @param message audit message to enqueue (may be {@code null})
     */
    @Override
    public void audit(String message) {
        if (message == null || !running.get()) {
            return;
        }
        if (!queue.offer(message)) {
            droppedCount.incrementAndGet();
        }
    }

    /**
     * Enqueues a raw {@link AuditEvent} without blocking or formatting on the caller thread.
     * Events are ignored if {@code null} or if the sink is not running; drops are counted when the
     * queue is full.
     *
     * @param event structured audit event to enqueue (may be {@code null})
     */
    @Override
    public void audit(AuditEvent event) {
        if (event == null || !running.get()) {
            return;
        }
        if (!queue.offer(event)) {
            droppedCount.incrementAndGet();
        }
    }

    /**
     * Returns {@code true} while the background writer thread is running and accepting new items.
     *
     * @return {@code true} if active
     */
    public boolean isRunning() {
        return running.get();
    }

    /**
     * Returns the total number of individual audit events and messages written to the target
     * stream.
     *
     * @return count of written items
     */
    public long getWrittenCount() {
        return writtenCount.get();
    }

    /**
     * Returns the total number of audit events and messages dropped because the queue was full.
     *
     * @return count of dropped items
     */
    public long getDroppedCount() {
        return droppedCount.get();
    }

    /**
     * Returns the total number of runtime errors encountered while formatting or writing batches on
     * the background thread.
     *
     * @return count of writer errors
     */
    public long getErrorCount() {
        return errorCount.get();
    }

    private void runWriterLoop() {
        List<Object> batch = new ArrayList<Object>(MAX_BATCH_SIZE);
        StringBuilder buffer = new StringBuilder(1024);
        String lineSeparator = System.lineSeparator();

        while (!forceStop.get() && (running.get() || !queue.isEmpty())) {
            try {
                Object first;
                if (!running.get()) {
                    first = queue.poll();
                } else {
                    first = queue.poll(POLL_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
                }
                if (first == null) {
                    flushDropWarningIfDue(buffer, lineSeparator, false);
                    continue;
                }
                batch.clear();
                batch.add(first);
                if (MAX_BATCH_SIZE > 1) {
                    queue.drainTo(batch, MAX_BATCH_SIZE - 1);
                }
                writeBatch(batch, buffer, lineSeparator);
            } catch (InterruptedException ignored) {
                if (forceStop.get()) {
                    break;
                }
                if (!running.get() && queue.isEmpty()) {
                    break;
                }
            } catch (RuntimeException ex) {
                errorCount.incrementAndGet();
            }
        }

        if (!forceStop.get()) {
            try {
                flushDropWarningIfDue(buffer, lineSeparator, true);
            } catch (RuntimeException ex) {
                errorCount.incrementAndGet();
            }
        }
    }

    private void writeBatch(List<Object> batch, StringBuilder buffer, String lineSeparator) {
        buffer.setLength(0);
        appendDropWarningIfDue(buffer, lineSeparator, false);
        int itemCount = batch.size();
        for (int i = 0; i < itemCount; i++) {
            Object item = batch.get(i);
            if (item instanceof AuditEvent) {
                buffer.append(((AuditEvent) item).format());
            } else {
                buffer.append(String.valueOf(item));
            }
            buffer.append(lineSeparator);
        }
        final String payload = buffer.toString();
        final int writtenInBatch = itemCount;
        RuleDispatcher.runAsAgent(() -> {
            targetStream.print(payload);
            targetStream.flush();
        });
        writtenCount.addAndGet(writtenInBatch);
    }

    private void flushDropWarningIfDue(StringBuilder buffer, String lineSeparator, boolean force) {
        buffer.setLength(0);
        if (!appendDropWarningIfDue(buffer, lineSeparator, force)) {
            return;
        }
        final String warningPayload = buffer.toString();
        RuleDispatcher.runAsAgent(() -> {
            targetStream.print(warningPayload);
            targetStream.flush();
        });
    }

    private boolean appendDropWarningIfDue(StringBuilder buffer, String lineSeparator, boolean force) {
        long totalDropped = droppedCount.get();
        long unreported = totalDropped - lastReportedDroppedCount;
        if (unreported <= 0L) {
            return false;
        }
        long now = System.nanoTime();
        if (!force && hasReportedDrops && (now - lastDropWarningNanos) < DROP_WARNING_INTERVAL_NANOS) {
            return false;
        }
        buffer.append("[ByteRules][WARN] AsyncStderrAuditSink dropped ")
                .append(unreported)
                .append(" audit event(s) due to full queue")
                .append(lineSeparator);
        lastReportedDroppedCount = totalDropped;
        hasReportedDrops = true;
        lastDropWarningNanos = now;
        return true;
    }
}
