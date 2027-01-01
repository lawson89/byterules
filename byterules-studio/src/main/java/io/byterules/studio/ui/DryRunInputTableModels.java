package io.byterules.studio.ui;

import io.byterules.studio.dryrun.TypedValueSpec;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Editable input table models (method arguments and RuleContext attributes) used by {@link DryRunTesterPanel}.
 */
final class DryRunInputTableModels {

    private DryRunInputTableModels() {
    }

    private static final class ArgRow {
        private TypedValueSpec.ValueType type;
        private String value;

        private ArgRow(TypedValueSpec.ValueType type, String value) {
            this.type = type;
            this.value = value;
        }
    }

    static final class ArgsTableModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"#", "Type", "Value"};
        private final List<ArgRow> rows = new ArrayList<>();

        public void setRows(List<TypedValueSpec> specs) {
            rows.clear();
            if (specs != null) {
                for (TypedValueSpec spec : specs) {
                    if (spec != null) {
                        rows.add(new ArgRow(spec.getType(), spec.getRawValue()));
                    }
                }
            }
            fireTableDataChanged();
        }

        public void addRow(TypedValueSpec.ValueType type, String value) {
            rows.add(new ArgRow(type, value));
            fireTableDataChanged();
        }

        public void removeRow(int index) {
            if (index >= 0 && index < rows.size()) {
                rows.remove(index);
                fireTableDataChanged();
            }
        }

        public int moveRow(int index, int delta) {
            int target = index + delta;
            if (index < 0 || index >= rows.size() || target < 0 || target >= rows.size()) {
                return -1;
            }
            ArgRow item = rows.remove(index);
            rows.add(target, item);
            fireTableDataChanged();
            return target;
        }

        public List<TypedValueSpec> toSpecs() {
            List<TypedValueSpec> list = new ArrayList<>(rows.size());
            for (ArgRow row : rows) {
                list.add(new TypedValueSpec(row.type, row.value));
            }
            return list;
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
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex > 0;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            ArgRow row = rows.get(rowIndex);
            if (columnIndex == 0) {
                return Integer.valueOf(rowIndex);
            }
            if (columnIndex == 1) {
                return row.type;
            }
            return row.value;
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            ArgRow row = rows.get(rowIndex);
            if (columnIndex == 1 && aValue instanceof TypedValueSpec.ValueType) {
                row.type = (TypedValueSpec.ValueType) aValue;
            } else if (columnIndex == 2 && aValue != null) {
                row.value = aValue.toString();
            }
        }
    }

    private static final class AttrRow {
        private String key;
        private TypedValueSpec.ValueType type;
        private String value;

        private AttrRow(String key, TypedValueSpec.ValueType type, String value) {
            this.key = key;
            this.type = type;
            this.value = value;
        }
    }

    static final class AttributesTableModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"Key", "Type", "Value"};
        private final List<AttrRow> rows = new ArrayList<>();

        public void addRow(String key, TypedValueSpec.ValueType type, String value) {
            rows.add(new AttrRow(key, type, value));
            fireTableDataChanged();
        }

        public void removeRow(int index) {
            if (index >= 0 && index < rows.size()) {
                rows.remove(index);
                fireTableDataChanged();
            }
        }

        public Map<String, TypedValueSpec> toMap() {
            Map<String, TypedValueSpec> map = new LinkedHashMap<>();
            for (AttrRow row : rows) {
                if (row.key != null && !row.key.trim().isEmpty()) {
                    map.put(row.key.trim(), new TypedValueSpec(row.type, row.value));
                }
            }
            return map;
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
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return true;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            AttrRow row = rows.get(rowIndex);
            if (columnIndex == 0) {
                return row.key;
            }
            if (columnIndex == 1) {
                return row.type;
            }
            return row.value;
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            AttrRow row = rows.get(rowIndex);
            if (columnIndex == 0 && aValue != null) {
                row.key = aValue.toString();
            } else if (columnIndex == 1 && aValue instanceof TypedValueSpec.ValueType) {
                row.type = (TypedValueSpec.ValueType) aValue;
            } else if (columnIndex == 2 && aValue != null) {
                row.value = aValue.toString();
            }
        }
    }
}
