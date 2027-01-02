package io.byterules.studio.ui;

import io.byterules.studio.authoring.ValidationDiagnostic;
import io.byterules.studio.bundles.BundleTreeModelHelper;
import io.byterules.studio.bundles.BundleWorkspaceSnapshot;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Consumer;

/**
 * Collapsible validation status and diagnostics footer bar used by {@link BundleExplorerPanel}.
 */
final class CollapsibleDiagnosticsBar extends JPanel {

    private final JLabel validationStatusLabel = new JLabel("No bundles loaded");
    private final JButton toggleDiagnosticsButton = new JButton("Details");
    private final DiagnosticsTableModel diagnosticsTableModel = new DiagnosticsTableModel(false);
    private final JTable diagnosticsTable = new JTable(diagnosticsTableModel);
    private final JScrollPane diagnosticsTableScroll = new JScrollPane(diagnosticsTable);
    private boolean expanded = false;
    private Consumer<ValidationDiagnostic> diagnosticClickListener;

    CollapsibleDiagnosticsBar() {
        super(new BorderLayout(4, 2));
        applyTheme();

        JPanel diagHeader = new JPanel(new BorderLayout(8, 0));
        diagHeader.setOpaque(false);
        validationStatusLabel.setFont(validationStatusLabel.getFont().deriveFont(Font.BOLD));
        diagHeader.add(validationStatusLabel, BorderLayout.CENTER);
        toggleDiagnosticsButton.setMargin(new Insets(1, 8, 1, 8));
        diagHeader.add(toggleDiagnosticsButton, BorderLayout.EAST);
        add(diagHeader, BorderLayout.NORTH);

        diagnosticsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        diagnosticsTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        diagnosticsTable.getColumnModel().getColumn(0).setPreferredWidth(70);
        diagnosticsTable.getColumnModel().getColumn(1).setPreferredWidth(180);
        diagnosticsTable.getColumnModel().getColumn(2).setPreferredWidth(55);
        diagnosticsTableScroll.setPreferredSize(new Dimension(200, 115));
        diagnosticsTableScroll.setVisible(false);
        add(diagnosticsTableScroll, BorderLayout.CENTER);

        toggleDiagnosticsButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                setExpanded(!expanded);
            }
        });

        diagnosticsTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = diagnosticsTable.rowAtPoint(e.getPoint());
                if (row >= 0) {
                    ValidationDiagnostic diag = diagnosticsTableModel.getAt(row);
                    if (diag != null && diag.getFilePath() != null && diagnosticClickListener != null) {
                        diagnosticClickListener.accept(diag);
                    }
                }
            }
        });
    }

    void setDiagnosticClickListener(Consumer<ValidationDiagnostic> listener) {
        this.diagnosticClickListener = listener;
    }

    void updateFromSnapshot(BundleWorkspaceSnapshot snapshot) {
        List<ValidationDiagnostic> diagnostics = BundleTreeModelHelper.collectDiagnostics(snapshot);
        diagnosticsTableModel.setDiagnostics(diagnostics);

        if (snapshot.getRootPaths().isEmpty()) {
            validationStatusLabel.setText("No bundle directories configured — click Open Bundle Directory to begin");
            validationStatusLabel.setForeground(DialogFormHelper.resolveMutedForeground());
            setExpanded(false);
            toggleDiagnosticsButton.setEnabled(false);
        } else if (snapshot.isOverallValid()) {
            validationStatusLabel.setText(BundleTreeModelHelper.formatWorkspaceStatusSummary(snapshot));
            validationStatusLabel.setForeground(StudioThemeColors.STATUS_PASS_COLOR);
            toggleDiagnosticsButton.setEnabled(false);
            setExpanded(false);
        } else {
            validationStatusLabel.setText(BundleTreeModelHelper.formatWorkspaceStatusSummary(snapshot));
            validationStatusLabel.setForeground(StudioThemeColors.STATUS_ERROR_COLOR);
            toggleDiagnosticsButton.setEnabled(!diagnostics.isEmpty());
            setExpanded(!diagnostics.isEmpty());
        }
    }

    void setValidating() {
        validationStatusLabel.setText("Validating...");
        validationStatusLabel.setForeground(UIManager.getColor("Label.foreground"));
    }

    void showError(String statusText, List<ValidationDiagnostic> diagnostics) {
        validationStatusLabel.setText(statusText);
        validationStatusLabel.setForeground(StudioThemeColors.STATUS_ERROR_COLOR);
        diagnosticsTableModel.setDiagnostics(diagnostics);
        boolean hasDiagnostics = diagnostics != null && !diagnostics.isEmpty();
        toggleDiagnosticsButton.setEnabled(hasDiagnostics);
        setExpanded(hasDiagnostics);
    }

    void setExpanded(boolean expanded) {
        this.expanded = expanded;
        diagnosticsTableScroll.setVisible(expanded);
        if (expanded) {
            toggleDiagnosticsButton.setText("Hide");
        } else {
            toggleDiagnosticsButton.setText("Details");
        }
        revalidate();
        repaint();
        if (getParent() != null) {
            getParent().revalidate();
        }
    }

    void applyTheme() {
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, StudioThemeColors.resolveSeparatorColor()),
                BorderFactory.createEmptyBorder(3, 6, 3, 6)));
    }
}
