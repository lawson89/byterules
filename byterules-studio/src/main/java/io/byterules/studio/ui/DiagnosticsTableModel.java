package io.byterules.studio.ui;

import io.byterules.studio.authoring.ValidationDiagnostic;

import javax.swing.table.AbstractTableModel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared table model for displaying {@link ValidationDiagnostic} rows in either
 * 4-column ({@code Severity, File, Line, Message}) or 5-column
 * ({@code Severity, File, Line, Col, Message}) layouts.
 */
final class DiagnosticsTableModel extends AbstractTableModel {

    private static final String[] COLUMNS_WITHOUT_COLUMN = {"Severity", "File", "Line", "Message"};
    private static final String[] COLUMNS_WITH_COLUMN = {"Severity", "File", "Line", "Col", "Message"};

    private final boolean includeColumn;
    private final List<ValidationDiagnostic> rows = new ArrayList<>();

    DiagnosticsTableModel(boolean includeColumn) {
        this.includeColumn = includeColumn;
    }

    void setDiagnostics(List<ValidationDiagnostic> diagnostics) {
        rows.clear();
        if (diagnostics != null) {
            rows.addAll(diagnostics);
        }
        fireTableDataChanged();
    }

    ValidationDiagnostic getAt(int row) {
        if (row < 0 || row >= rows.size()) {
            return null;
        }
        return rows.get(row);
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        if (includeColumn) {
            return COLUMNS_WITH_COLUMN.length;
        }
        return COLUMNS_WITHOUT_COLUMN.length;
    }

    @Override
    public String getColumnName(int column) {
        if (includeColumn) {
            return COLUMNS_WITH_COLUMN[column];
        }
        return COLUMNS_WITHOUT_COLUMN[column];
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        ValidationDiagnostic diag = rows.get(rowIndex);
        if (columnIndex == 0) {
            return diag.getSeverity().name();
        }
        if (columnIndex == 1) {
            Path filePath = diag.getFilePath();
            if (filePath != null && filePath.getFileName() != null) {
                return filePath.getFileName().toString();
            }
            if (filePath != null) {
                return filePath.toString();
            }
            return "-";
        }
        if (columnIndex == 2) {
            return Integer.valueOf(diag.getLine());
        }
        if (includeColumn) {
            if (columnIndex == 3) {
                return Integer.valueOf(diag.getColumn());
            }
            return diag.getMessage();
        }
        return diag.getMessage();
    }
}
