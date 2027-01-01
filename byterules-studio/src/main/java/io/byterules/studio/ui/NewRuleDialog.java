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
    private final JTextField targetValuesField = new JTextField(28);
    private final JTextField methodsField = new JTextField("execute", 24);
    private final JTextField paramsField = new JTextField(24);

    private final JComboBox<HandlerSourceType> handlerTypeCombo = new JComboBox<>(HandlerSourceType.values());
    private final JTextField handlerClassField = new JTextField(24);
    private final JTextField scriptFileField = new JTextField(24);
    private final JTextField inlineExprField = new JTextField("true", 28);
    private final JLabel handlerDetailLabel = new JLabel("Java Handler Class:");
    private final JPanel handlerDetailHolder = new JPanel(new BorderLayout());
    private final JLabel targetKindHintLabel = DialogFormHelper.createHintLabel(" ");
    private final JLabel handlerTypeHintLabel = DialogFormHelper.createHintLabel(" ");
    private final JLabel errorLabel = new JLabel(" ");

    private boolean classEditedManually = false;
    private boolean scriptEditedManually = false;
    private ScaffoldResult result;

    NewRuleDialog(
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

        DialogFormHelper.setPlaceholder(ruleIdField, "block-shell-exec");
        DialogFormHelper.setPlaceholder(messageField, "Human-readable message emitted on violation or audit");
        DialogFormHelper.setPlaceholder(methodsField, "execute, start, <init>");
        DialogFormHelper.setPlaceholder(paramsField, "java.lang.String, int");
        DialogFormHelper.setPlaceholder(handlerClassField, "BlockShellExecHandler");
        DialogFormHelper.setPlaceholder(scriptFileField, "block-shell-exec.jexl");
        DialogFormHelper.setPlaceholder(inlineExprField, "arg0 != null && proc.isShell(arg0)");

        initLayout();
        wireEvents();
        updateTargetKindHints();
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
        DialogFormHelper.addRow(form, gbc, row++, "Target Bundle:", bundleCombo);
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Rule ID:",
                ruleIdField,
                "Unique within this bundle; combined with Bundle ID as bundleId:ruleId.",
                "<html>Allowed characters: letters, digits, <code>.</code>, <code>_</code>, <code>-</code>.<br>"
                        + "Example: <code>block-shell-exec</code></html>");
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Phase (when):",
                whenCombo,
                "ENTRY: before call (inspect args/block). EXIT: after call (inspect/override return). BOTH: both.",
                "<html><b>ENTRY</b>: Runs before method body executes; ideal for blocking or auditing arguments.<br>"
                        + "<b>EXIT</b>: Runs after method returns; can inspect or override <code>returnValue</code>.<br>"
                        + "<b>BOTH</b>: Runs on entry and on exit.</html>");
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Mode:",
                modeCombo,
                "SECURITY is always active; TEST only runs when Test Mode is enabled.",
                "<html><b>SECURITY</b>: Always active in production and Studio.<br>"
                        + "<b>TEST</b>: Only compiled when <code>-Dbyterules.test.enabled=true</code> or Test Mode is checked.</html>");
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Action:",
                actionCombo,
                "AUDIT logs events, BLOCK throws RuleBlockedException, INJECT overrides/simulates faults.",
                "<html><b>AUDIT</b>: Record an audit event only.<br>"
                        + "<b>BLOCK</b>: Enforce policy and block execution.<br>"
                        + "<b>INJECT</b>: Fault-injection or return override rule.</html>");
        DialogFormHelper.addRow(form, gbc, row++, "Message:", messageField);
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Target Kind:",
                targetKindCombo,
                null,
                "<html>Choose how ByteRules selects target classes:<br>"
                        + "<b>CLASSES</b>: Exact class name(s).<br>"
                        + "<b>SUPERTYPE</b>: Subtypes/implementations of a base class or interface.</html>");
        DialogFormHelper.addRow(form, gbc, row++, "Target Class(es) / Supertype:", targetValuesField);
        gbc.gridx = 1;
        gbc.gridy = row++;
        gbc.weightx = 1.0;
        gbc.insets = new Insets(0, 5, 6, 4);
        form.add(targetKindHintLabel, gbc);
        gbc.insets = new Insets(4, 4, 4, 4);

        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Method(s) (comma-sep):",
                methodsField,
                "Comma-separated method names (use <init> for constructors).",
                null);
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Params (optional, comma-sep):",
                paramsField,
                "Optional exact parameter type list for overload matching (e.g. java.lang.String, int).",
                "<html>When provided, Dry-Run Tester can auto-populate matching typed argument rows.</html>");
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Handler Type:",
                handlerTypeCombo,
                null,
                "<html><b>JEXL_EXPR</b>: Inline expression directly in <code>bundle.toml</code>.<br>"
                        + "<b>JEXL_SCRIPT</b>: External <code>.jexl</code> script file under <code>scripts/</code>.<br>"
                        + "<b>JAVA_FILE</b>: Janino-compiled <code>.java</code> handler class under <code>handlers/</code>.</html>");
        gbc.gridx = 1;
        gbc.gridy = row++;
        gbc.weightx = 1.0;
        gbc.insets = new Insets(0, 5, 6, 4);
        form.add(handlerTypeHintLabel, gbc);
        gbc.insets = new Insets(4, 4, 4, 4);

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

        targetKindCombo.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                updateTargetKindHints();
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

    private void updateTargetKindHints() {
        NewRuleRequest.TargetKind kind = (NewRuleRequest.TargetKind) targetKindCombo.getSelectedItem();
        DialogFormHelper.setPlaceholder(targetValuesField, targetPlaceholderForKind(kind));
        targetKindHintLabel.setText(targetHintForKind(kind));
    }

    private void updateHandlerDetailField() {
        HandlerSourceType type = (HandlerSourceType) handlerTypeCombo.getSelectedItem();
        handlerTypeHintLabel.setText(handlerHintForType(type));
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

    static String targetPlaceholderForKind(NewRuleRequest.TargetKind kind) {
        if (kind == NewRuleRequest.TargetKind.SUPERTYPE) {
            return "java.sql.Statement";
        }
        return "java.lang.ProcessBuilder, com.acme.SampleService";
    }

    static String targetHintForKind(NewRuleRequest.TargetKind kind) {
        if (kind == NewRuleRequest.TargetKind.SUPERTYPE) {
            return "Matches any class extending or implementing this interface/base class.";
        }
        return "Comma-separated exact fully qualified class names.";
    }

    static String handlerHintForType(HandlerSourceType type) {
        if (type == HandlerSourceType.JEXL_SCRIPT) {
            return "External .jexl script file under scripts/ compiled by Apache Commons JEXL 3.";
        }
        if (type == HandlerSourceType.JAVA_FILE) {
            return "Janino-compiled .java RuleHandler class under handlers/.";
        }
        return "Inline JEXL expression embedded directly in bundle.toml.";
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

    ScaffoldResult getResult() {
        return result;
    }

    /**
     * Shows the modal New Rule wizard dialog.
     *
     * @param parent parent component used to resolve the owning window
     * @param bundleDirectories available loaded bundle directories
     * @param preselectedBundleDir initially selected bundle directory (may be {@code null})
     * @param scaffolder scaffolding service
     * @return the {@link ScaffoldResult}, or {@code null} if canceled
     */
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
