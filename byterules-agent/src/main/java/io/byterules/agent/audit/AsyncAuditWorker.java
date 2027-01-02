package io.byterules.agent.audit;

import java.util.Collection;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared bounded queue, atomic lifecycle state, daemon thread startup, and two-phase graceful drain
 * helper for asynchronous audit sinks.
 */
final class AsyncAuditWorker<T> {

    static final long POLL_TIMEOUT_MILLIS = 100L;
    static final long STOP_DRAIN_MILLIS = 250L;
    static final long FORCE_STOP_JOIN_MILLIS = 100L;

    final ArrayBlockingQueue<T> queue;
    final AtomicBoolean running = new AtomicBoolean(false);
    final AtomicBoolean forceStop = new AtomicBoolean(false);
    final AtomicLong droppedCount = new AtomicLong(0L);
    final AtomicLong errorCount = new AtomicLong(0L);

    private final String threadName;
    private volatile Thread workerThread;

    AsyncAuditWorker(int queueCapacity, String threadName) {
        if (queueCapacity <= 0) {
            throw new IllegalArgumentException(
                    "queueCapacity must be positive, got: " + queueCapacity);
        }
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
        this.threadName = threadName;
    }

    boolean start(Runnable loop) {
        if (running.get()) {
            return false;
        }
        forceStop.set(false);
        running.set(true);
        Thread thread = new Thread(loop, threadName);
        thread.setDaemon(true);
        this.workerThread = thread;
        thread.start();
        return true;
    }

    boolean stop() {
        if (!running.compareAndSet(true, false)) {
            return false;
        }
        Thread thread = this.workerThread;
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
            this.workerThread = null;
        }
        return true;
    }

    void offer(T item) {
        if (item == null || !running.get()) {
            return;
        }
        if (!queue.offer(item)) {
            droppedCount.incrementAndGet();
        }
    }

    boolean shouldContinue() {
        return !forceStop.get() && (running.get() || !queue.isEmpty());
    }

    T pollNext() throws InterruptedException {
        if (!running.get()) {
            return queue.poll();
        }
        return queue.poll(POLL_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
    }

    int drainTo(Collection<? super T> target, int maxElements) {
        return queue.drainTo(target, maxElements);
    }

    boolean isRunning() {
        return running.get();
    }

    boolean isForceStopped() {
        return forceStop.get();
    }

    long getDroppedCount() {
        return droppedCount.get();
    }

    long getErrorCount() {
        return errorCount.get();
    }

    void incrementErrorCount() {
        errorCount.incrementAndGet();
    }
}