package io.byterules.studio.ui;

import io.byterules.studio.StudioCliArgs;
import io.byterules.studio.audit.AuditEventExporter;
import io.byterules.studio.audit.AuditEventFilter;
import io.byterules.studio.audit.AuditEventJsonParser;
import io.byterules.studio.audit.AuditEventTableModel;
import io.byterules.studio.audit.ReceivedAuditEvent;
import io.byterules.studio.audit.UdpAuditReceiver;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumnModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Live loopback UDP audit receiver, filterable ring-buffer table, and detail inspector.
 */
public final class LiveAuditViewerPanel extends JPanel {

    private static final int DRAIN_BATCH_LIMIT = 500;
    private static final int POLL_INTERVAL_MS = 100;

    private final UdpAuditReceiver receiver;
    private final AuditEventTableModel tableModel = new AuditEventTableModel();
    private final JTable eventTable = new JTable(tableModel);
    private final Timer pollTimer;

    private final JTextField portField;
    private final JButton listenStopButton = new JButton("Listen");
    private final JToggleButton pauseButton = new JToggleButton("Pause");
    private final JCheckBox autoScrollCheckbox = new JCheckBox("Auto-scroll", true);
    private final JButton clearButton = new JButton("Clear");
    private final JButton exportButton = new JButton("Export...");

    private final JComboBox<String> actionFilterCombo = new JComboBox<>(
            new String[]{AuditEventFilter.ACTION_ALL, "BLOCK", "AUDIT", "INJECT"});
    private final DefaultComboBoxModel<String> appFilterModel = new DefaultComboBoxModel<>();
    private final JComboBox<String> appFilterCombo = new JComboBox<>(appFilterModel);
    private final JTextField searchField = new JTextField(20);
    private final JLabel countLabel = new JLabel("Showing 0 / 0 retained");
    private final JLabel inlineStatusLabel = new JLabel("");

    private final JLabel truncatedBadgeLabel = new JLabel("[TRUNCATED]");
    private final JButton copyJsonButton = new JButton("Copy JSON");
    private final JTextArea detailFieldsArea = new JTextArea();

    private Runnable statusListener;

    /**
     * Creates the live UDP audit viewer panel initialized to {@code initialPort}.
     *
     * @param initialPort loopback UDP port to prefill and bind
     */
    public LiveAuditViewerPanel(int initialPort) {
        this.receiver = new UdpAuditReceiver(initialPort);
        this.portField = new JTextField(String.valueOf(initialPort), 6);
        this.appFilterModel.addElement(AuditEventFilter.APP_ALL);
        this.pollTimer = new Timer(POLL_INTERVAL_MS, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                drainReceiverEvents();
            }
        });

        setLayout(new BorderLayout(6, 6));
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        initLayout();
        wireEvents();
        updateCountLabel();
        updateButtonStates();
    }

    private void initLayout() {
        JPanel controlsWrapper = new JPanel(new GridLayout(2, 1, 4, 4));

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        row1.add(new JLabel("Loopback 127.0.0.1 Port:"));
        row1.add(portField);
        row1.add(listenStopButton);
        row1.add(pauseButton);
        row1.add(autoScrollCheckbox);
        row1.add(clearButton);
        row1.add(exportButton);
        inlineStatusLabel.setForeground(StudioThemeColors.STATUS_ERROR_COLOR);
        row1.add(inlineStatusLabel);

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        row2.add(new JLabel("Action:"));
        row2.add(actionFilterCombo);
        row2.add(new JLabel("App / PID:"));
        row2.add(appFilterCombo);
        row2.add(new JLabel("Search:"));
        row2.add(searchField);
        row2.add(countLabel);

        controlsWrapper.add(row1);
        controlsWrapper.add(row2);
        add(controlsWrapper, BorderLayout.NORTH);

        eventTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        eventTable.getTableHeader().setReorderingAllowed(false);
        eventTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        configureTableColumns();
        JScrollPane tableScroll = new JScrollPane(eventTable);

        JPanel inspectorPanel = new JPanel(new BorderLayout(4, 4));
        inspectorPanel.setBorder(BorderFactory.createTitledBorder("Event Detail Inspector"));

        JPanel inspectorHeader = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        truncatedBadgeLabel.setForeground(new Color(215, 130, 30));
        truncatedBadgeLabel.setFont(truncatedBadgeLabel.getFont().deriveFont(Font.BOLD));
        truncatedBadgeLabel.setVisible(false);
        copyJsonButton.setEnabled(false);
        inspectorHeader.add(copyJsonButton);
        inspectorHeader.add(truncatedBadgeLabel);
        inspectorPanel.add(inspectorHeader, BorderLayout.NORTH);

        detailFieldsArea.setEditable(false);
        detailFieldsArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        detailFieldsArea.setLineWrap(true);
        detailFieldsArea.setWrapStyleWord(true);
        inspectorPanel.add(new JScrollPane(detailFieldsArea), BorderLayout.CENTER);

        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tableScroll, inspectorPanel);
        splitPane.setResizeWeight(0.68);
        splitPane.setContinuousLayout(true);
        add(splitPane, BorderLayout.CENTER);
    }

    private void configureTableColumns() {
        TableColumnModel columns = eventTable.getColumnModel();
        columns.getColumn(AuditEventTableModel.COL_TIME).setPreferredWidth(185);
        columns.getColumn(AuditEventTableModel.COL_ACTION).setPreferredWidth(80);
        columns.getColumn(AuditEventTableModel.COL_ACTION).setCellRenderer(new ActionBadgeCellRenderer());
        columns.getColumn(AuditEventTableModel.COL_APP).setPreferredWidth(150);
        columns.getColumn(AuditEventTableModel.COL_RULE).setPreferredWidth(210);
        columns.getColumn(AuditEventTableModel.COL_USER).setPreferredWidth(100);
        columns.getColumn(AuditEventTableModel.COL_SIGNATURE).setPreferredWidth(260);
        columns.getColumn(AuditEventTableModel.COL_MESSAGE).setPreferredWidth(320);
    }

    private void wireEvents() {
        listenStopButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggleListening();
            }
        });

        pauseButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                tableModel.setPaused(pauseButton.isSelected());
                if (!tableModel.isPaused()) {
                    syncAppFilterOptions();
                }
                updatePauseButtonText();
                updateCountLabel();
            }
        });

        clearButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                clearEvents();
            }
        });

        exportButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                exportViaDialog("csv");
            }
        });

        ActionListener filterChanged = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                applyFilterFromControls();
            }
        };
        actionFilterCombo.addActionListener(filterChanged);
        appFilterCombo.addActionListener(filterChanged);

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applyFilterFromControls();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applyFilterFromControls();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applyFilterFromControls();
            }
        });

        eventTable.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            @Override
            public void valueChanged(ListSelectionEvent e) {
                if (!e.getValueIsAdjusting()) {
                    updateInspector();
                }
            }
        });

        copyJsonButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int selectedRow = eventTable.getSelectedRow();
                ReceivedAuditEvent selected = tableModel.getEventAt(selectedRow);
                if (selected != null) {
                    String json = AuditEventJsonParser.toPrettyJson(selected);
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(json), null);
                }
            }
        });
    }

    /** Starts listening on the configured loopback UDP port if valid. */
    public void startListeningIfConfigured() {
        int port = parseConfiguredPort();
        if (port < 1) {
            return;
        }
        startOnPort(port, false);
    }

    /** Toggles the loopback UDP audit listener between running and stopped states. */
    public void toggleListening() {
        if (receiver.isRunning()) {
            receiver.stop();
            pollTimer.stop();
            inlineStatusLabel.setText("");
            updateButtonStates();
            notifyStatusChanged();
            return;
        }
        int port = parseConfiguredPort();
        if (port < 1) {
            JOptionPane.showMessageDialog(
                    this,
                    "UDP port must be an integer between 1 and 65535.",
                    "Invalid UDP Port",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        startOnPort(port, true);
    }

    private void startOnPort(int port, boolean showDialogOnError) {
        try {
            receiver.rebind(port);
            if (!pollTimer.isRunning()) {
                pollTimer.start();
            }
            inlineStatusLabel.setText("");
            updateButtonStates();
            notifyStatusChanged();
        } catch (IOException ex) {
            String message = "Cannot bind 127.0.0.1:" + port + " — " + ex.getMessage();
            inlineStatusLabel.setText(message);
            updateButtonStates();
            notifyStatusChanged();
            if (showDialogOnError) {
                JOptionPane.showMessageDialog(
                        this,
                        message,
                        "UDP Listener Bind Failed",
                        JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    /** Stops the UDP listener and the Swing drain timer. */
    public void stopListeningAndTimer() {
        pollTimer.stop();
        receiver.stop();
        updateButtonStates();
        notifyStatusChanged();
    }

    /** Clears all displayed and buffered audit events and resets the app filter dropdown. */
    public void clearEvents() {
        tableModel.clear();
        resetAppFilterCombo();
        updateCountLabel();
        updateInspector();
    }

    /** Opens a save dialog to export the currently filtered events as CSV or JSONL. */
    public void exportViaDialog(String defaultFormat) {
        List<ReceivedAuditEvent> snapshot = tableModel.getFilteredEventsSnapshot();
        if (snapshot.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "No matching audit events to export.",
                    "Export Audit Events",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Export Audit Events");
        FileNameExtensionFilter csvFilter = new FileNameExtensionFilter("CSV (*.csv)", "csv");
        FileNameExtensionFilter jsonlFilter = new FileNameExtensionFilter("JSON Lines (*.jsonl)", "jsonl");
        chooser.addChoosableFileFilter(csvFilter);
        chooser.addChoosableFileFilter(jsonlFilter);
        if ("jsonl".equalsIgnoreCase(defaultFormat)) {
            chooser.setFileFilter(jsonlFilter);
            chooser.setSelectedFile(new File("byterules-audit.jsonl"));
        } else {
            chooser.setFileFilter(csvFilter);
            chooser.setSelectedFile(new File("byterules-audit.csv"));
        }

        int result = chooser.showSaveDialog(this);
        if (result != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return;
        }

        File targetFile = chooser.getSelectedFile();
        boolean useJsonl = chooser.getFileFilter() == jsonlFilter
                || targetFile.getName().toLowerCase(Locale.ROOT).endsWith(".jsonl");
        Path outputPath = ensureExtension(targetFile, useJsonl);

        try {
            if (useJsonl) {
                AuditEventExporter.exportJsonl(snapshot, outputPath);
            } else {
                AuditEventExporter.exportCsv(snapshot, outputPath);
            }
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Failed to export audit events: " + ex.getMessage(),
                    "Export Error",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private static Path ensureExtension(File file, boolean jsonl) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        if (jsonl && !name.endsWith(".jsonl")) {
            return new File(file.getParentFile(), file.getName() + ".jsonl").toPath();
        }
        if (!jsonl && !name.endsWith(".csv")) {
            return new File(file.getParentFile(), file.getName() + ".csv").toPath();
        }
        return file.toPath();
    }

    private void drainReceiverEvents() {
        List<ReceivedAuditEvent> batch = new ArrayList<>();
        receiver.drainTo(batch, DRAIN_BATCH_LIMIT);
        if (!batch.isEmpty()) {
            tableModel.appendBatch(batch);
            syncAppFilterOptions();
            updatePauseButtonText();
            updateCountLabel();
            if (autoScrollCheckbox.isSelected() && !tableModel.isPaused() && tableModel.getRowCount() > 0) {
                int lastRow = tableModel.getRowCount() - 1;
                Rectangle rect = eventTable.getCellRect(lastRow, 0, true);
                eventTable.scrollRectToVisible(rect);
            }
        }
        notifyStatusChanged();
    }

    private void applyFilterFromControls() {
        String action = (String) actionFilterCombo.getSelectedItem();
        String app = (String) appFilterCombo.getSelectedItem();
        String search = searchField.getText();
        tableModel.setFilter(new AuditEventFilter(action, app, search));
        updateCountLabel();
        updateInspector();
    }

    private void syncAppFilterOptions() {
        Set<String> known = tableModel.getKnownAppLabels();
        for (String label : known) {
            boolean exists = false;
            for (int i = 0; i < appFilterModel.getSize(); i++) {
                if (label.equals(appFilterModel.getElementAt(i))) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                appFilterModel.addElement(label);
            }
        }
    }

    private void resetAppFilterCombo() {
        appFilterModel.removeAllElements();
        appFilterModel.addElement(AuditEventFilter.APP_ALL);
        appFilterCombo.setSelectedIndex(0);
    }

    private void updateInspector() {
        int selectedRow = eventTable.getSelectedRow();
        ReceivedAuditEvent event = tableModel.getEventAt(selectedRow);
        if (event == null) {
            detailFieldsArea.setText("Select an audit event row to inspect full details.");
            truncatedBadgeLabel.setVisible(false);
            copyJsonButton.setEnabled(false);
            return;
        }
        truncatedBadgeLabel.setVisible(event.isTruncated());
        copyJsonButton.setEnabled(true);

        StringBuilder sb = new StringBuilder();
        sb.append("Sequence        : ").append(event.getSequence()).append('\n');
        sb.append("Timestamp       : ").append(event.getTimestamp()).append('\n');
        sb.append("Action          : ").append(event.getAction()).append('\n');
        sb.append("App Name        : ").append(event.getAppName()).append('\n');
        sb.append("PID             : ").append(event.getPid()).append('\n');
        sb.append("Schema Version  : ").append(event.getSchemaVersion()).append('\n');
        sb.append("Bundle ID       : ").append(event.getBundleId()).append('\n');
        sb.append("Rule ID         : ").append(event.getRuleId()).append('\n');
        sb.append("Qualified Rule  : ").append(event.getQualifiedRuleId()).append('\n');
        sb.append("User            : ").append(event.getUser()).append('\n');
        sb.append("Truncated       : ").append(event.isTruncated()).append('\n');
        sb.append("Signature       : ").append(event.getSignature()).append('\n');
        sb.append("Message         : ").append(event.getMessage()).append('\n');
        detailFieldsArea.setText(sb.toString());
        detailFieldsArea.setCaretPosition(0);
    }

    private void updatePauseButtonText() {
        if (tableModel.isPaused()) {
            pauseButton.setText("Paused (" + tableModel.getPausedBufferedCount() + " buffered)");
        } else {
            pauseButton.setText("Pause");
        }
    }

    private void updateCountLabel() {
        countLabel.setText(
                "Showing " + tableModel.getRowCount() + " / " + tableModel.getTotalRetainedCount() + " retained");
    }

    private void updateButtonStates() {
        boolean running = receiver.isRunning();
        if (running) {
            listenStopButton.setText("Stop");
            portField.setEnabled(false);
        } else {
            listenStopButton.setText("Listen");
            portField.setEnabled(true);
        }
    }

    private int parseConfiguredPort() {
        return StudioCliArgs.parseUdpPort(portField.getText());
    }

    /** Returns the configured UDP port when valid, otherwise {@code fallbackPort}. */
    public int getConfiguredPortOrDefault(int fallbackPort) {
        int parsed = parseConfiguredPort();
        if (parsed < 1) {
            return fallbackPort;
        }
        return parsed;
    }

    /** Returns a short status-bar summary of the receiver state and bound port. */
    public String getStatusSummary() {
        String state;
        if (receiver.isRunning()) {
            state = "UDP: Listening on " + UdpAuditReceiver.LOOPBACK_HOST + ":" + receiver.getBoundPort();
        } else {
            state = "UDP: Stopped";
        }
        return state
                + " | Rx: " + receiver.getReceivedCount()
                + " | Drop: " + receiver.getDroppedCount()
                + " | Bad: " + receiver.getMalformedCount();
    }

    /** Sets the listener notified when receiver status text changes. */
    public void setStatusListener(Runnable statusListener) {
        this.statusListener = statusListener;
    }

    private void notifyStatusChanged() {
        if (statusListener != null) {
            statusListener.run();
        }
    }

    private static final class ActionBadgeCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(
                JTable table,
                Object value,
                boolean isSelected,
                boolean hasFocus,
                int row,
                int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setFont(getFont().deriveFont(Font.BOLD));
            if (isSelected) {
                return this;
            }
            String text;
            if (value == null) {
                text = "";
            } else {
                text = value.toString().toUpperCase(Locale.ROOT);
            }
            setForeground(StudioThemeColors.actionForeground(text, UIManager.getColor("Table.foreground")));
            return this;
        }
    }
}
