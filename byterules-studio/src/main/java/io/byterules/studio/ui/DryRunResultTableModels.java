package io.byterules.studio.ui;

import io.byterules.bootstrap.AuditEvent;
import io.byterules.studio.dryrun.TypedValueSpec;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Read-only result table models (captured audit events and RuleContext snapshot) used by {@link DryRunTesterPanel}.
 */
final class DryRunResultTableModels {

    private DryRunResultTableModels() {
    }

    static final class AuditEventsTableModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"Timestamp", "Action", "Rule", "User", "Message"};
        private final List<AuditEvent> rows = new ArrayList<>();

        public void setEvents(List<AuditEvent> events) {
            rows.clear();
            if (events != null) {
                rows.addAll(events);
            }
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            AuditEvent ev = rows.get(rowIndex);
            if (columnIndex == 0) {
                return String.valueOf(ev.getTimestamp());
            }
            if (columnIndex == 1) {
                return ev.getAction();
            }
            if (columnIndex == 2) {
                return ev.getQualifiedRuleId();
            }
            if (columnIndex == 3) {
                return ev.getUser();
            }
            return ev.getMessage();
        }
    }

    static final class ContextSnapshotTableModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"Key", "Value"};
        private final List<Map.Entry<String, Object>> rows = new ArrayList<>();

        public void setSnapshot(Map<String, Object> snapshot) {
            rows.clear();
            if (snapshot != null) {
                rows.addAll(snapshot.entrySet());
            }
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            Map.Entry<String, Object> entry = rows.get(rowIndex);
            if (columnIndex == 0) {
                return entry.getKey();
            }
            return TypedValueSpec.formatValue(entry.getValue());
        }
    }
}
