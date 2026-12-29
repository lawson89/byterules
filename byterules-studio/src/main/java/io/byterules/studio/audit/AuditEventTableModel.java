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

    public static final int DEFAULT_CAPACITY = 10000;

    public static final int COL_TIME = 0;
    public static final int COL_ACTION = 1;
    public static final int COL_APP = 2;
    public static final int COL_RULE = 3;
    public static final int COL_USER = 4;
    public static final int COL_SIGNATURE = 5;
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
    private long pauseDroppedCount;

    public AuditEventTableModel() {
        this(DEFAULT_CAPACITY);
    }

    public AuditEventTableModel(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive, got: " + capacity);
        }
        this.capacity = capacity;
        this.allEvents = new ArrayDeque<>(Math.min(capacity, 1024));
        this.pauseBuffer = new ArrayDeque<>(Math.min(capacity, 256));
    }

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
                    pauseDroppedCount++;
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

    public void setPaused(boolean paused) {
        if (this.paused == paused) {
            return;
        }
        this.paused = paused;
        if (!paused && !pauseBuffer.isEmpty()) {
            List<ReceivedAuditEvent> flushed = new ArrayList<>(pauseBuffer);
            pauseBuffer.clear();
            pauseDroppedCount = 0L;
            appendToActiveModel(flushed);
        }
    }

    public boolean isPaused() {
        return paused;
    }

    public int getPausedBufferedCount() {
        return pauseBuffer.size();
    }

    public long getPauseDroppedCount() {
        return pauseDroppedCount;
    }

    public void setFilter(AuditEventFilter newFilter) {
        if (newFilter == null) {
            this.filter = AuditEventFilter.empty();
        } else {
            this.filter = newFilter;
        }
        rebuildFilteredEvents();
        fireTableDataChanged();
    }

    public AuditEventFilter getFilter() {
        return filter;
    }

    public void clear() {
        allEvents.clear();
        pauseBuffer.clear();
        pauseDroppedCount = 0L;
        filteredEvents.clear();
        knownAppLabels.clear();
        fireTableDataChanged();
    }

    public ReceivedAuditEvent getEventAt(int row) {
        if (row < 0 || row >= filteredEvents.size()) {
            return null;
        }
        return filteredEvents.get(row);
    }

    public List<ReceivedAuditEvent> getAllEventsSnapshot() {
        return Collections.unmodifiableList(new ArrayList<>(allEvents));
    }

    public List<ReceivedAuditEvent> getFilteredEventsSnapshot() {
        return Collections.unmodifiableList(new ArrayList<>(filteredEvents));
    }

    public int getTotalRetainedCount() {
        return allEvents.size();
    }

    public Set<String> getKnownAppLabels() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(knownAppLabels));
    }

    public int getCapacity() {
        return capacity;
    }

    @Override
    public int getRowCount() {
        return filteredEvents.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMN_NAMES.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMN_NAMES[column];
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
        return String.class;
    }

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
