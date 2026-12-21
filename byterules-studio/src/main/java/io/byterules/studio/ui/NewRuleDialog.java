package io.byterules.studio.ui;

import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import io.byterules.studio.authoring.BundleScaffolder;
import io.byterules.studio.authoring.NewRuleRequest;
import io.byterules.studio.authoring.ScaffoldResult;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Modal wizard dialog for appending a new rule to an existing ByteRules bundle.
 */
public final class NewRuleDialog extends JDialog {

    private final BundleScaffolder scaffolder;
    private final List<Path> bundleDirectories;

    private final JComboBox<Path> bundleCombo = new JComboBox<>();
    private final JTextField ruleIdField = new JTextField(24);
    private final JComboBox<RuleWhen> whenCombo = new JComboBox<>(RuleWhen.values());
    private final JComboBox<RuleMode> modeCombo = new JComboBox<>(RuleMode.values());
    private final JComboBox<RuleAction> actionCombo = new JComboBox<>(RuleAction.values());
    private final JTextField messageField = new JTextField(28);

    private final JComboBox<NewRuleRequest.TargetKind> targetKindCombo =
            new JComboBox<>(NewRuleRequest.TargetKind.values());
    private final JTextField targetValuesField = new JTextField("com.example.SampleService", 28);
    private final JTextField methodsField = new JTextField("execute", 24);
    private final JTextField paramsField = new JTextField(24);

    private final JComboBox<HandlerSourceType> handlerTypeCombo = new JComboBox<>(HandlerSourceType.values());
    private final JTextField handlerClassField = new JTextField(24);
    private final JTextField scriptFileField = new JTextField(24);
    private final JTextField inlineExprField = new JTextField("true", 28);
    private final JLabel handlerDetailLabel = new JLabel("Java Handler Class:");
    private final JPanel handlerDetailHolder = new JPanel(new BorderLayout());
    private final JLabel errorLabel = new JLabel(" ");

    private boolean classEditedManually = false;
    private boolean scriptEditedManually = false;
    private ScaffoldResult result;

    public NewRuleDialog(
            Window owner,
            List<Path> bundleDirectories,
            Path preselectedBundleDir,
            BundleScaffolder scaffolder) {
        super(owner, "New ByteRules Rule", ModalityType.APPLICATION_MODAL);
        this.scaffolder = scaffolder;
        this.bundleDirectories = new ArrayList<>();
        if (bundleDirectories != null) {
            for (Path dir : bundleDirectories) {
                if (dir != null) {
                    Path normalized = dir.toAbsolutePath().normalize();
                    this.bundleDirectories.add(normalized);
                    bundleCombo.addItem(normalized);
                }
            }
        }
        if (preselectedBundleDir != null) {
            Path normalized = preselectedBundleDir.toAbsolutePath().normalize();
            if (!this.bundleDirectories.contains(normalized)) {
                this.bundleDirectories.add(normalized);
                bundleCombo.addItem(normalized);
            }
            bundleCombo.setSelectedItem(normalized);
        }
        whenCombo.setSelectedItem(RuleWhen.ENTRY);
        modeCombo.setSelectedItem(RuleMode.SECURITY);
        actionCombo.setSelectedItem(RuleAction.BLOCK);
        handlerTypeCombo.setSelectedItem(HandlerSourceType.JAVA_FILE);

        initLayout();
        wireEvents();
        updateHandlerDetailField();
        pack();
        setResizable(true);
        setLocationRelativeTo(owner);
    }

    private void initLayout() {
        setLayout(new BorderLayout(8, 8));
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(12, 14, 6, 14));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        int row = 0;
        addRow(form, gbc, row++, "Target Bundle:", bundleCombo);
        addRow(form, gbc, row++, "Rule ID:", ruleIdField);
        addRow(form, gbc, row++, "Phase (when):", whenCombo);
        addRow(form, gbc, row++, "Mode:", modeCombo);
        addRow(form, gbc, row++, "Action:", actionCombo);
        addRow(form, gbc, row++, "Message:", messageField);
        addRow(form, gbc, row++, "Target Kind:", targetKindCombo);
        addRow(form, gbc, row++, "Target Class(es) / Regex:", targetValuesField);
        addRow(form, gbc, row++, "Method(s) (comma-sep):", methodsField);
        addRow(form, gbc, row++, "Params (optional, comma-sep):", paramsField);
        addRow(form, gbc, row++, "Handler Type:", handlerTypeCombo);

        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        gbc.gridwidth = 1;
        form.add(handlerDetailLabel, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(handlerDetailHolder, gbc);
        row++;

        Color errColor = UIManager.getColor("Component.error.focusedBorderColor");
        if (errColor == null) {
            errColor = new Color(198, 40, 40);
        }
        errorLabel.setForeground(errColor);
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 2;
        form.add(errorLabel, gbc);

        add(form, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        JButton cancelButton = new JButton("Cancel");
        cancelButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                result = null;
                dispose();
            }
        });
        JButton createButton = new JButton("Add Rule");
        createButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                onAddRule();
            }
        });
        buttons.add(cancelButton);
        buttons.add(createButton);
        add(buttons, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(createButton);
    }

    private void wireEvents() {
        ruleIdField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                syncSuggestedNames();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                syncSuggestedNames();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                syncSuggestedNames();
            }
        });

        handlerClassField.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override
            public void keyTyped(java.awt.event.KeyEvent e) {
                classEditedManually = true;
            }
        });
        scriptFileField.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override
            public void keyTyped(java.awt.event.KeyEvent e) {
                scriptEditedManually = true;
            }
        });

        handlerTypeCombo.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                updateHandlerDetailField();
            }
        });
    }

    private void syncSuggestedNames() {
        String ruleId = ruleIdField.getText();
        if (!classEditedManually) {
            handlerClassField.setText(BundleScaffolder.suggestHandlerClassName(ruleId));
        }
        if (!scriptEditedManually) {
            scriptFileField.setText(BundleScaffolder.suggestScriptFileName(ruleId));
        }
    }

    private void updateHandlerDetailField() {
        HandlerSourceType type = (HandlerSourceType) handlerTypeCombo.getSelectedItem();
        handlerDetailHolder.removeAll();
        if (type == HandlerSourceType.JAVA_FILE) {
            handlerDetailLabel.setText("Java Handler Class:");
            handlerDetailHolder.add(handlerClassField, BorderLayout.CENTER);
        } else if (type == HandlerSourceType.JEXL_SCRIPT) {
            handlerDetailLabel.setText("JEXL Script File:");
            handlerDetailHolder.add(scriptFileField, BorderLayout.CENTER);
        } else {
            handlerDetailLabel.setText("Inline JEXL Expr:");
            handlerDetailHolder.add(inlineExprField, BorderLayout.CENTER);
        }
        handlerDetailHolder.revalidate();
        handlerDetailHolder.repaint();
    }

    private void onAddRule() {
        Path bundleDir = (Path) bundleCombo.getSelectedItem();
        if (bundleDir == null) {
            errorLabel.setText("No bundle directory selected.");
            return;
        }
        NewRuleRequest request = new NewRuleRequest(
                bundleDir,
                ruleIdField.getText(),
                (RuleWhen) whenCombo.getSelectedItem(),
                (RuleMode) modeCombo.getSelectedItem(),
                (RuleAction) actionCombo.getSelectedItem(),
                messageField.getText(),
                (NewRuleRequest.TargetKind) targetKindCombo.getSelectedItem(),
                splitCommaValues(targetValuesField.getText()),
                splitCommaValues(methodsField.getText()),
                splitCommaValues(paramsField.getText()),
                (HandlerSourceType) handlerTypeCombo.getSelectedItem(),
                handlerClassField.getText(),
                scriptFileField.getText(),
                inlineExprField.getText());
        try {
            result = scaffolder.addRule(request);
            dispose();
        } catch (RuntimeException ex) {
            errorLabel.setText(ex.getMessage());
        }
    }

    private static List<String> splitCommaValues(String raw) {
        List<String> list = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            return list;
        }
        String[] parts = raw.split(",");
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                list.add(trimmed);
            }
        }
        return list;
    }

    private static void addRow(
            JPanel panel,
            GridBagConstraints gbc,
            int row,
            String labelText,
            java.awt.Component component) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        gbc.gridwidth = 1;
        panel.add(new JLabel(labelText), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        panel.add(component, gbc);
    }

    public ScaffoldResult getResult() {
        return result;
    }

    public static ScaffoldResult showDialog(
            java.awt.Component parent,
            List<Path> bundleDirectories,
            Path preselectedBundleDir,
            BundleScaffolder scaffolder) {
        Window owner = null;
        if (parent != null) {
            owner = SwingUtilities.getWindowAncestor(parent);
        }
        NewRuleDialog dialog = new NewRuleDialog(owner, bundleDirectories, preselectedBundleDir, scaffolder);
        dialog.setVisible(true);
        return dialog.getResult();
    }
}
