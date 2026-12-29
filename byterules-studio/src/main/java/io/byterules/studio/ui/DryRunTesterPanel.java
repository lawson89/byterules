package io.byterules.studio.ui;

import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.AuditEvent;
import io.byterules.studio.bundles.BundleEntry;
import io.byterules.studio.bundles.BundleWorkspaceSnapshot;
import io.byterules.studio.dryrun.DryRunOutcome;
import io.byterules.studio.dryrun.DryRunPhase;
import io.byterules.studio.dryrun.DryRunRequest;
import io.byterules.studio.dryrun.DryRunResult;
import io.byterules.studio.dryrun.ParameterTypeMapper;
import io.byterules.studio.dryrun.RuleDryRunService;
import io.byterules.studio.dryrun.TypedValueSpec;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Interactive Dry-Run Rule Tester panel for compiling and executing a rule in-process against synthetic inputs.
 */
public final class DryRunTesterPanel extends JPanel {

    private final RuleDryRunService dryRunService;

    private final JComboBox<RuleChoice> ruleCombo = new JComboBox<>();
    private final JLabel ruleMetaLabel = new JLabel("Select a rule to test.");
    private final JComboBox<DryRunPhase> phaseCombo = new JComboBox<>(DryRunPhase.values());
    private final JButton runButton = new JButton("Run Dry-Run");

    private final JTextField signatureField = new JTextField(36);
    private final ArgsTableModel argsModel = new ArgsTableModel();
    private final JTable argsTable = new JTable(argsModel);

    private final JComboBox<TypedValueSpec.ValueType> returnTypeCombo =
            new JComboBox<>(TypedValueSpec.ValueType.values());
    private final JTextField returnValueField = new JTextField(28);
    private final JTextField userField = new JTextField(20);
    private final AttributesTableModel attributesModel = new AttributesTableModel();
    private final JTable attributesTable = new JTable(attributesModel);

    private final JLabel outcomeBadge = new JLabel("READY");
    private final JLabel durationLabel = new JLabel("-");
    private final JTextArea detailsArea = new JTextArea(8, 50);
    private final AuditEventsTableModel auditModel = new AuditEventsTableModel();
    private final JTable auditTable = new JTable(auditModel);
    private final ContextSnapshotTableModel snapshotModel = new ContextSnapshotTableModel();
    private final JTable snapshotTable = new JTable(snapshotModel);

    private boolean testModeEnabled = false;
    private String lastSelectedRuleId;

    public DryRunTesterPanel() {
        this(new RuleDryRunService());
    }

    public DryRunTesterPanel(RuleDryRunService dryRunService) {
        this.dryRunService = dryRunService;
        returnTypeCombo.setSelectedItem(TypedValueSpec.ValueType.NULL);
        DialogFormHelper.setPlaceholder(signatureField, "com.example.Service.execute(java.lang.String)");
        DialogFormHelper.setPlaceholder(returnValueField, "Optional return value (used in EXIT phase)");
        DialogFormHelper.setPlaceholder(userField, "alice (optional RuleContext user)");
        initLayout();
        wireEvents();
    }

    private void initLayout() {
        setLayout(new BorderLayout(6, 6));
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        JPanel topBar = new JPanel(new BorderLayout(6, 4));
        JPanel selectorRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        selectorRow.add(new JLabel("Rule:"));
        ruleCombo.setPreferredSize(new Dimension(380, 26));
        selectorRow.add(ruleCombo);
        selectorRow.add(new JLabel("Phase:"));
        selectorRow.add(phaseCombo);
        runButton.setFont(runButton.getFont().deriveFont(Font.BOLD));
        selectorRow.add(runButton);

        topBar.add(selectorRow, BorderLayout.NORTH);
        ruleMetaLabel.setBorder(BorderFactory.createEmptyBorder(0, 8, 4, 8));
        topBar.add(ruleMetaLabel, BorderLayout.SOUTH);
        add(topBar, BorderLayout.NORTH);

        JPanel inputPanel = buildInputPanel();
        JPanel resultPanel = buildResultPanel();

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, inputPanel, resultPanel);
        splitPane.setResizeWeight(0.48);
        splitPane.setOneTouchExpandable(true);
        add(splitPane, BorderLayout.CENTER);
    }

    private JPanel buildInputPanel() {
        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.setBorder(BorderFactory.createTitledBorder("Synthetic Invocation Input"));

        JPanel headerForm = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 4, 3, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0.0;
        headerForm.add(new JLabel("Signature:"), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        headerForm.add(signatureField, gbc);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.weightx = 0.0;
        headerForm.add(new JLabel("Return Value:"), gbc);
        JPanel retPanel = new JPanel(new BorderLayout(4, 0));
        retPanel.add(returnTypeCombo, BorderLayout.WEST);
        retPanel.add(returnValueField, BorderLayout.CENTER);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        headerForm.add(retPanel, gbc);

        gbc.gridx = 0;
        gbc.gridy = 2;
        gbc.weightx = 0.0;
        headerForm.add(new JLabel("User (RuleContext):"), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        headerForm.add(userField, gbc);

        panel.add(headerForm, BorderLayout.NORTH);

        JPanel argsSection = new JPanel(new BorderLayout(4, 4));
        argsSection.setBorder(BorderFactory.createTitledBorder("Arguments"));
        JComboBox<TypedValueSpec.ValueType> argTypeEditor = new JComboBox<>(TypedValueSpec.ValueType.values());
        argsTable.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(argTypeEditor));
        argsTable.getColumnModel().getColumn(0).setPreferredWidth(35);
        argsTable.getColumnModel().getColumn(1).setPreferredWidth(95);
        argsTable.getColumnModel().getColumn(2).setPreferredWidth(240);
        argsSection.add(new JScrollPane(argsTable), BorderLayout.CENTER);

        JPanel argsButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        JButton addArgBtn = new JButton("+ Arg");
        addArgBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                argsModel.addRow(TypedValueSpec.ValueType.STRING, "");
            }
        });
        JButton removeArgBtn = new JButton("- Arg");
        removeArgBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                argsModel.removeRow(argsTable.getSelectedRow());
            }
        });
        JButton upArgBtn = new JButton("Up");
        upArgBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int sel = argsTable.getSelectedRow();
                int moved = argsModel.moveRow(sel, -1);
                if (moved >= 0) {
                    argsTable.setRowSelectionInterval(moved, moved);
                }
            }
        });
        JButton downArgBtn = new JButton("Down");
        downArgBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int sel = argsTable.getSelectedRow();
                int moved = argsModel.moveRow(sel, 1);
                if (moved >= 0) {
                    argsTable.setRowSelectionInterval(moved, moved);
                }
            }
        });
        argsButtons.add(addArgBtn);
        argsButtons.add(removeArgBtn);
        argsButtons.add(upArgBtn);
        argsButtons.add(downArgBtn);
        argsSection.add(argsButtons, BorderLayout.SOUTH);

        JPanel attrsSection = new JPanel(new BorderLayout(4, 4));
        attrsSection.setBorder(BorderFactory.createTitledBorder("RuleContext Attributes"));
        JComboBox<TypedValueSpec.ValueType> attrTypeEditor = new JComboBox<>(TypedValueSpec.ValueType.values());
        attributesTable.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(attrTypeEditor));
        attributesTable.getColumnModel().getColumn(0).setPreferredWidth(120);
        attributesTable.getColumnModel().getColumn(1).setPreferredWidth(90);
        attributesTable.getColumnModel().getColumn(2).setPreferredWidth(180);
        attrsSection.add(new JScrollPane(attributesTable), BorderLayout.CENTER);

        JPanel attrButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        JButton addAttrBtn = new JButton("+ Attribute");
        addAttrBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                attributesModel.addRow("key", TypedValueSpec.ValueType.STRING, "");
            }
        });
        JButton removeAttrBtn = new JButton("- Attribute");
        removeAttrBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                attributesModel.removeRow(attributesTable.getSelectedRow());
            }
        });
        attrButtons.add(addAttrBtn);
        attrButtons.add(removeAttrBtn);
        attrsSection.add(attrButtons, BorderLayout.SOUTH);

        JSplitPane tablesSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, argsSection, attrsSection);
        tablesSplit.setResizeWeight(0.55);
        tablesSplit.setOneTouchExpandable(true);
        panel.add(tablesSplit, BorderLayout.CENTER);

        return panel;
    }

    private JPanel buildResultPanel() {
        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.setBorder(BorderFactory.createTitledBorder("Dry-Run Output"));

        JPanel statusStrip = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        outcomeBadge.setOpaque(true);
        outcomeBadge.setFont(outcomeBadge.getFont().deriveFont(Font.BOLD));
        outcomeBadge.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        statusStrip.add(new JLabel("Outcome:"));
        statusStrip.add(outcomeBadge);
        statusStrip.add(new JLabel("Duration:"));
        statusStrip.add(durationLabel);
        panel.add(statusStrip, BorderLayout.NORTH);

        detailsArea.setEditable(false);
        detailsArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        JTabbedPane resultTabs = new JTabbedPane();
        resultTabs.addTab("Summary / Details", new JScrollPane(detailsArea));
        resultTabs.addTab("Audit Events", new JScrollPane(auditTable));
        resultTabs.addTab("Context Snapshot", new JScrollPane(snapshotTable));
        panel.add(resultTabs, BorderLayout.CENTER);

        return panel;
    }

    private void wireEvents() {
        ruleCombo.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                onRuleSelected();
            }
        });
        runButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                executeDryRun();
            }
        });
    }

    public void updateWorkspaceSnapshot(BundleWorkspaceSnapshot snapshot) {
        RuleChoice previous = (RuleChoice) ruleCombo.getSelectedItem();
        String prevId = null;
        if (previous != null) {
            prevId = previous.rule.getQualifiedId();
        }

        ruleCombo.removeAllItems();
        if (snapshot != null) {
            this.testModeEnabled = snapshot.isTestModeEnabled();
            for (BundleEntry entry : snapshot.getEntries()) {
                RuleBundle bundle = entry.getBundle();
                if (bundle != null) {
                    for (RuleDefinition rule : bundle.getRules()) {
                        ruleCombo.addItem(new RuleChoice(entry.getSourcePath(), rule));
                    }
                }
            }
        }

        if (prevId != null) {
            for (int i = 0; i < ruleCombo.getItemCount(); i++) {
                if (prevId.equals(ruleCombo.getItemAt(i).rule.getQualifiedId())) {
                    ruleCombo.setSelectedIndex(i);
                    break;
                }
            }
        }
        onRuleSelected();
    }

    public void selectRule(Path bundleDir, String qualifiedRuleId) {
        if (qualifiedRuleId == null) {
            return;
        }
        for (int i = 0; i < ruleCombo.getItemCount(); i++) {
            RuleChoice choice = ruleCombo.getItemAt(i);
            boolean idMatches = qualifiedRuleId.equals(choice.rule.getQualifiedId());
            boolean dirMatches = bundleDir == null || bundleDir.toAbsolutePath().normalize()
                    .equals(choice.bundleDirectory.toAbsolutePath().normalize());
            if (idMatches && dirMatches) {
                ruleCombo.setSelectedIndex(i);
                onRuleSelected();
                return;
            }
        }
    }

    private void onRuleSelected() {
        RuleChoice selected = (RuleChoice) ruleCombo.getSelectedItem();
        if (selected == null) {
            ruleMetaLabel.setText("No rules available. Load or scaffold a bundle first.");
            runButton.setEnabled(false);
            lastSelectedRuleId = null;
            return;
        }
        runButton.setEnabled(true);
        RuleDefinition rule = selected.rule;
        ruleMetaLabel.setText("ID: " + rule.getQualifiedId()
                + " | Mode: " + rule.getMode()
                + " | Action: " + rule.getAction()
                + " | When: " + rule.getWhen()
                + " | Handler: " + rule.getHandlerSource().getType());

        if (rule.getWhen() == RuleWhen.ENTRY) {
            phaseCombo.setSelectedItem(DryRunPhase.ENTRY);
        } else if (rule.getWhen() == RuleWhen.EXIT) {
            phaseCombo.setSelectedItem(DryRunPhase.EXIT);
        } else {
            phaseCombo.setSelectedItem(DryRunPhase.BOTH);
        }

        signatureField.setText(suggestSignature(rule.getTarget()));

        String qualifiedId = rule.getQualifiedId();
        boolean ruleChanged = lastSelectedRuleId == null || !lastSelectedRuleId.equals(qualifiedId);
        if (ruleChanged) {
            lastSelectedRuleId = qualifiedId;
            if (rule.getTarget() != null && rule.getTarget().hasParams()) {
                argsModel.setRows(ParameterTypeMapper.suggestArguments(rule.getTarget()));
            }
        }
    }

    private static String suggestSignature(TargetMatcherSpec target) {
        if (target == null) {
            return "com.example.Target.execute()";
        }
        String className = "com.example.Target";
        if (target.hasClasses() && !target.getClasses().isEmpty()) {
            className = target.getClasses().get(0);
        } else if (target.hasSupertype()) {
            className = target.getSupertype();
        }
        String method = "execute";
        if (!target.getMethods().isEmpty()) {
            method = target.getMethods().get(0);
        }
        StringBuilder params = new StringBuilder();
        if (target.hasParams()) {
            List<String> paramList = target.getParams();
            for (int i = 0; i < paramList.size(); i++) {
                if (i > 0) {
                    params.append(", ");
                }
                params.append(paramList.get(i));
            }
        }
        return className + "." + method + "(" + params + ")";
    }

    private void executeDryRun() {
        RuleChoice selected = (RuleChoice) ruleCombo.getSelectedItem();
        if (selected == null) {
            return;
        }
        if (argsTable.isEditing()) {
            argsTable.getCellEditor().stopCellEditing();
        }
        if (attributesTable.isEditing()) {
            attributesTable.getCellEditor().stopCellEditing();
        }

        List<TypedValueSpec> args = argsModel.toSpecs();
        TypedValueSpec retSpec = new TypedValueSpec(
                (TypedValueSpec.ValueType) returnTypeCombo.getSelectedItem(),
                returnValueField.getText());
        Map<String, TypedValueSpec> attrs = attributesModel.toMap();

        final DryRunRequest request = new DryRunRequest(
                selected.bundleDirectory,
                selected.rule.getQualifiedId(),
                testModeEnabled,
                (DryRunPhase) phaseCombo.getSelectedItem(),
                signatureField.getText(),
                args,
                retSpec,
                userField.getText(),
                attrs,
                DryRunRequest.DEFAULT_TIMEOUT_MILLIS);

        runButton.setEnabled(false);
        outcomeBadge.setText("RUNNING...");
        outcomeBadge.setBackground(new Color(25, 118, 210));
        outcomeBadge.setForeground(Color.WHITE);

        new SwingWorker<DryRunResult, Void>() {
            @Override
            protected DryRunResult doInBackground() {
                return dryRunService.execute(request);
            }

            @Override
            protected void done() {
                runButton.setEnabled(true);
                try {
                    displayResult(get());
                } catch (Exception ex) {
                    outcomeBadge.setText("ERROR");
                    outcomeBadge.setBackground(new Color(198, 40, 40));
                    outcomeBadge.setForeground(Color.WHITE);
                    detailsArea.setText(ex.toString());
                }
            }
        }.execute();
    }

    private void displayResult(DryRunResult result) {
        DryRunOutcome outcome = result.getOutcome();
        outcomeBadge.setText(outcome.name());
        outcomeBadge.setForeground(Color.WHITE);
        if (outcome == DryRunOutcome.ALLOWED) {
            outcomeBadge.setBackground(new Color(46, 125, 50));
        } else if (outcome == DryRunOutcome.RETURN_OVERRIDDEN) {
            outcomeBadge.setBackground(new Color(239, 108, 0));
        } else if (outcome == DryRunOutcome.BLOCKED) {
            outcomeBadge.setBackground(new Color(198, 40, 40));
        } else {
            outcomeBadge.setBackground(new Color(109, 76, 65));
        }
        durationLabel.setText(result.getDurationMillis() + " ms");

        StringBuilder sb = new StringBuilder();
        sb.append("Outcome: ").append(outcome.name()).append("\n");
        sb.append("Elapsed: ").append(result.getDurationMillis()).append(" ms\n\n");
        if (outcome == DryRunOutcome.BLOCKED) {
            sb.append("Blocked Rule ID: ").append(result.getBlockedRuleId()).append("\n");
            sb.append("Message: ").append(result.getBlockedMessage()).append("\n");
        } else if (outcome == DryRunOutcome.RETURN_OVERRIDDEN) {
            sb.append("--- Initial Return Value ---\n");
            sb.append(TypedValueSpec.formatValue(result.getInitialReturnValue())).append("\n\n");
            sb.append("--- Overridden Return Value ---\n");
            sb.append(TypedValueSpec.formatValue(result.getFinalReturnValue())).append("\n");
        } else if (outcome == DryRunOutcome.COMPILE_ERROR
                || outcome == DryRunOutcome.HANDLER_ERROR
                || outcome == DryRunOutcome.TIMED_OUT) {
            sb.append("Error Class: ").append(result.getErrorClassName()).append("\n");
            sb.append("Message: ").append(result.getErrorMessage()).append("\n");
            if (result.getStackTrace() != null && !result.getStackTrace().isEmpty()) {
                sb.append("\nStack Trace:\n").append(result.getStackTrace());
            }
        } else {
            sb.append("Invocation allowed.\n");
            sb.append("Return Value: ").append(TypedValueSpec.formatValue(result.getFinalReturnValue())).append("\n");
        }
        detailsArea.setText(sb.toString());
        detailsArea.setCaretPosition(0);

        auditModel.setEvents(result.getAuditEvents());
        snapshotModel.setSnapshot(result.getContextSnapshot());
    }

    private static final class RuleChoice {
        private final Path bundleDirectory;
        private final RuleDefinition rule;

        private RuleChoice(Path bundleDirectory, RuleDefinition rule) {
            this.bundleDirectory = bundleDirectory;
            this.rule = rule;
        }

        @Override
        public String toString() {
            return rule.getQualifiedId() + " (" + rule.getWhen() + " / " + rule.getAction() + ")";
        }
    }

    private static final class ArgRow {
        private TypedValueSpec.ValueType type;
        private String value;

        private ArgRow(TypedValueSpec.ValueType type, String value) {
            this.type = type;
            this.value = value;
        }
    }

    private static final class ArgsTableModel extends AbstractTableModel {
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

    private static final class AttributesTableModel extends AbstractTableModel {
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

    private static final class AuditEventsTableModel extends AbstractTableModel {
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

    private static final class ContextSnapshotTableModel extends AbstractTableModel {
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
