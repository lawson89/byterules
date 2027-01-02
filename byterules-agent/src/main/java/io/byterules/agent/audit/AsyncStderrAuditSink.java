package io.byterules.agent.audit;

import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.RuleDispatcher;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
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
    private static final long DROP_WARNING_INTERVAL_NANOS = 5_000_000_000L;
    private static final String WRITER_THREAD_NAME = "byterules-audit-stderr-writer";

    private final PrintStream targetStream;
    private final AsyncAuditWorker<Object> worker;
    private final AtomicLong writtenCount = new AtomicLong(0L);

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
        if (targetStream == null) {
            throw new IllegalArgumentException("targetStream must not be null");
        }
        this.worker = new AsyncAuditWorker<Object>(queueCapacity, WRITER_THREAD_NAME);
        this.targetStream = targetStream;
    }

    /**
     * Starts the background daemon writer thread. Calling this method when already running is a
     * no-op.
     */
    public synchronized void start() {
        worker.start(this::runWriterLoop);
    }

    /**
     * Stops accepting new events and gracefully drains queued items for up to
     * {@value AsyncAuditWorker#STOP_DRAIN_MILLIS} milliseconds before forcing the writer thread to
     * terminate. Calling this method when already stopped is a no-op.
     */
    public synchronized void stop() {
        worker.stop();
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
        worker.offer(message);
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
        worker.offer(event);
    }

    /**
     * Returns {@code true} while the background writer thread is running and accepting new items.
     *
     * @return {@code true} if active
     */
    public boolean isRunning() {
        return worker.isRunning();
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
        return worker.getDroppedCount();
    }

    /**
     * Returns the total number of runtime errors encountered while formatting or writing batches on
     * the background thread.
     *
     * @return count of writer errors
     */
    public long getErrorCount() {
        return worker.getErrorCount();
    }

    private void runWriterLoop() {
        List<Object> batch = new ArrayList<Object>(MAX_BATCH_SIZE);
        StringBuilder buffer = new StringBuilder(1024);
        String lineSeparator = System.lineSeparator();

        while (worker.shouldContinue()) {
            try {
                Object first = worker.pollNext();
                if (first == null) {
                    flushDropWarningIfDue(buffer, lineSeparator, false);
                    continue;
                }
                batch.clear();
                batch.add(first);
                worker.drainTo(batch, MAX_BATCH_SIZE - 1);
                writeBatch(batch, buffer, lineSeparator);
            } catch (InterruptedException ignored) {
                if (worker.isForceStopped()) {
                    break;
                }
                if (!worker.shouldContinue()) {
                    break;
                }
            } catch (RuntimeException ex) {
                worker.incrementErrorCount();
            }
        }

        if (!worker.isForceStopped()) {
            try {
                flushDropWarningIfDue(buffer, lineSeparator, true);
            } catch (RuntimeException ex) {
                worker.incrementErrorCount();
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
        long totalDropped = worker.getDroppedCount();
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