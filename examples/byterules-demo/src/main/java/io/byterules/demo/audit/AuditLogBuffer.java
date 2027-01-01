package io.byterules.demo.audit;

import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;

import java.io.PrintStream;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Bounded thread-safe {@link AuditSink} that retains recent formatted audit entries for the demo
 * dashboard and mirrors them to an error stream.
 */
public final class AuditLogBuffer implements AuditSink {

    /** Default maximum number of formatted audit entries retained in memory. */
    public static final int DEFAULT_CAPACITY = 100;
    private static final DateTimeFormatter TIME_FORMATTER =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneOffset.UTC);

    private final int capacity;
    private final PrintStream errStream;
    private final Deque<String> entries = new ArrayDeque<>();

    /** Creates a buffer with {@link #DEFAULT_CAPACITY} capacity writing to {@link System#err}. */
    public AuditLogBuffer() {
        this(DEFAULT_CAPACITY, System.err);
    }

    /**
     * Creates a bounded audit buffer writing formatted lines to {@code errStream}.
     *
     * @param capacity maximum number of retained entries (must be positive)
     * @param errStream target stream for mirrored log lines
     */
    public AuditLogBuffer(int capacity, PrintStream errStream) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be > 0");
        }
        this.capacity = capacity;
        this.errStream = Objects.requireNonNull(errStream, "errStream must not be null");
    }

    /** {@inheritDoc} */
    @Override
    public void audit(AuditEvent event) {
        if (event == null) {
            return;
        }
        record(event.format());
    }

    /** {@inheritDoc} */
    @Override
    public void audit(String message) {
        if (message == null) {
            return;
        }
        if (message.startsWith("[ByteRules][")) {
            record(message);
        } else {
            record("[" + TIME_FORMATTER.format(Instant.now()) + " UTC] " + message);
        }
    }

    private void record(String formatted) {
        synchronized (this) {
            if (entries.size() >= capacity) {
                entries.removeLast();
            }
            entries.addFirst(formatted);
        }
        errStream.println(formatted);
    }

    /** Returns a snapshot of recent formatted audit entries (newest first). */
    public synchronized List<String> getRecentEntries() {
        return Collections.unmodifiableList(new ArrayList<>(entries));
    }

    /** Returns the number of entries currently retained. */
    public synchronized int size() {
        return entries.size();
    }

    /** Clears all retained audit entries. */
    public synchronized void clear() {
        entries.clear();
    }
}
