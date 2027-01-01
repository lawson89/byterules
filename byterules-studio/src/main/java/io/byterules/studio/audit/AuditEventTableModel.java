package io.byterules.studio.audit;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Bounded FIFO ring-buffer table model for live UDP audit events with pause buffering and filtering.
 */
public final class AuditEventTableModel extends AbstractTableModel {

    private static final int DEFAULT_CAPACITY = 10000;

    /** Column index for the event timestamp. */
    public static final int COL_TIME = 0;
    /** Column index for the event action. */
    public static final int COL_ACTION = 1;
    /** Column index for the emitting app/PID label. */
    public static final int COL_APP = 2;
    /** Column index for the rule identifier. */
    public static final int COL_RULE = 3;
    /** Column index for the user/principal label. */
    public static final int COL_USER = 4;
    /** Column index for the intercepted method signature. */
    public static final int COL_SIGNATURE = 5;
    /** Column index for the event message. */
    public static final int COL_MESSAGE = 6;

    private static final String[] COLUMN_NAMES = {
            "Time", "Action", "App / PID", "Rule", "User", "Signature", "Message"
    };

    private final int capacity;
    private final ArrayDeque<ReceivedAuditEvent> allEvents;
    private final ArrayDeque<ReceivedAuditEvent> pauseBuffer;
    private final List<ReceivedAuditEvent> filteredEvents = new ArrayList<>();
    private final Set<String> knownAppLabels = new LinkedHashSet<>();

    private AuditEventFilter filter = AuditEventFilter.empty();
    private boolean paused;

    /** Creates a table model with the default capacity of {@value #DEFAULT_CAPACITY} retained events. */
    public AuditEventTableModel() {
        this(DEFAULT_CAPACITY);
    }

    /**
     * Creates a table model with a bounded retention capacity.
     *
     * @param capacity maximum number of retained events (must be positive)
     */
    public AuditEventTableModel(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive, got: " + capacity);
        }
        this.capacity = capacity;
        this.allEvents = new ArrayDeque<>(Math.min(capacity, 1024));
        this.pauseBuffer = new ArrayDeque<>(Math.min(capacity, 256));
    }

    /**
     * Appends a batch of received events to the model (or to the pause buffer when paused).
     *
     * @param batch events to append (ignored when {@code null} or empty)
     */
    public void appendBatch(List<ReceivedAuditEvent> batch) {
        if (batch == null || batch.isEmpty()) {
            return;
        }
        if (paused) {
            for (ReceivedAuditEvent event : batch) {
                if (event == null) {
                    continue;
                }
                if (pauseBuffer.size() >= capacity) {
                    pauseBuffer.pollFirst();
                }
                pauseBuffer.addLast(event);
            }
            return;
        }
        appendToActiveModel(batch);
    }

    private void appendToActiveModel(List<ReceivedAuditEvent> events) {
        final int initialFilteredSize = filteredEvents.size();
        int evictedFromExisting = 0;
        ArrayDeque<ReceivedAuditEvent> newlyMatched = new ArrayDeque<>();
        for (ReceivedAuditEvent event : events) {
            if (event == null) {
                continue;
            }
            if (allEvents.size() >= capacity) {
                ReceivedAuditEvent removed = allEvents.pollFirst();
                if (removed != null && filter.matches(removed)) {
                    if (evictedFromExisting < initialFilteredSize) {
                        evictedFromExisting++;
                    } else {
                        newlyMatched.pollFirst();
                    }
                }
            }
            allEvents.addLast(event);
            knownAppLabels.add(event.getAppDisplayLabel());
            if (filter.matches(event)) {
                newlyMatched.addLast(event);
            }
        }

        if (evictedFromExisting > 0) {
            filteredEvents.subList(0, evictedFromExisting).clear();
            fireTableRowsDeleted(0, evictedFromExisting - 1);
        }

        if (!newlyMatched.isEmpty()) {
            int firstRow = filteredEvents.size();
            filteredEvents.addAll(newlyMatched);
            int lastRow = filteredEvents.size() - 1;
            fireTableRowsInserted(firstRow, lastRow);
        }
    }

    /**
     * Pauses or resumes live table updates, flushing any buffered events when resuming.
     *
     * @param paused {@code true} to buffer incoming events without updating rows
     */
    public void setPaused(boolean paused) {
        if (this.paused == paused) {
            return;
        }
        this.paused = paused;
        if (!paused && !pauseBuffer.isEmpty()) {
            List<ReceivedAuditEvent> flushed = new ArrayList<>(pauseBuffer);
            pauseBuffer.clear();
            appendToActiveModel(flushed);
        }
    }

    /** Returns {@code true} if live table updates are currently paused. */
    public boolean isPaused() {
        return paused;
    }

    /** Returns the number of events currently held in the pause buffer. */
    public int getPausedBufferedCount() {
        return pauseBuffer.size();
    }

    /**
     * Applies a new filter and rebuilds the visible row list.
     *
     * @param newFilter filter criteria (a {@code null} value resets to {@link AuditEventFilter#empty()})
     */
    public void setFilter(AuditEventFilter newFilter) {
        if (newFilter == null) {
            this.filter = AuditEventFilter.empty();
        } else {
            this.filter = newFilter;
        }
        rebuildFilteredEvents();
        fireTableDataChanged();
    }

    /** Clears all retained, buffered, and filtered events and known app labels. */
    public void clear() {
        allEvents.clear();
        pauseBuffer.clear();
        filteredEvents.clear();
        knownAppLabels.clear();
        fireTableDataChanged();
    }

    /** Returns the filtered event at {@code row}, or {@code null} if out of bounds. */
    public ReceivedAuditEvent getEventAt(int row) {
        if (row < 0 || row >= filteredEvents.size()) {
            return null;
        }
        return filteredEvents.get(row);
    }

    /** Returns an unmodifiable snapshot of the currently visible filtered events. */
    public List<ReceivedAuditEvent> getFilteredEventsSnapshot() {
        return Collections.unmodifiableList(new ArrayList<>(filteredEvents));
    }

    /** Returns the total number of retained events before filtering. */
    public int getTotalRetainedCount() {
        return allEvents.size();
    }

    /** Returns an unmodifiable snapshot of all app display labels observed so far. */
    public Set<String> getKnownAppLabels() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(knownAppLabels));
    }

    /** {@inheritDoc} */
    @Override
    public int getRowCount() {
        return filteredEvents.size();
    }

    /** {@inheritDoc} */
    @Override
    public int getColumnCount() {
        return COLUMN_NAMES.length;
    }

    /** {@inheritDoc} */
    @Override
    public String getColumnName(int column) {
        return COLUMN_NAMES[column];
    }

    /** {@inheritDoc} */
    @Override
    public Class<?> getColumnClass(int columnIndex) {
        return String.class;
    }

    /** {@inheritDoc} */
    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        ReceivedAuditEvent event = filteredEvents.get(rowIndex);
        switch (columnIndex) {
            case COL_TIME:
                return nonNullOrDash(event.getTimestamp());
            case COL_ACTION:
                return nonNullOrDash(event.getAction());
            case COL_APP:
                return event.getAppDisplayLabel();
            case COL_RULE:
                return event.getDisplayRuleId();
            case COL_USER:
                return nonNullOrDash(event.getUser());
            case COL_SIGNATURE:
                return nonNullOrDash(event.getSignature());
            case COL_MESSAGE:
                return nonNullOrDash(event.getMessage());
            default:
                return "";
        }
    }

    private void rebuildFilteredEvents() {
        filteredEvents.clear();
        for (ReceivedAuditEvent event : allEvents) {
            if (filter.matches(event)) {
                filteredEvents.add(event);
            }
        }
    }

    private static String nonNullOrDash(String value) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        return value;
    }
}
