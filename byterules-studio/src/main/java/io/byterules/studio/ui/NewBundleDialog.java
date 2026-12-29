package io.byterules.studio.ui;

import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleMode;
import io.byterules.studio.authoring.BundleScaffolder;
import io.byterules.studio.authoring.NewBundleRequest;
import io.byterules.studio.authoring.ScaffoldResult;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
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
import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Modal wizard dialog for scaffolding a new ByteRules bundle directory.
 */
public final class NewBundleDialog extends JDialog {

    private final BundleScaffolder scaffolder;
    private final JTextField parentDirField = new JTextField(28);
    private final JTextField bundleIdField = new JTextField(24);
    private final JTextField nameField = new JTextField(24);
    private final JTextField versionField = new JTextField("1.0.0", 12);
    private final JTextField descriptionField = new JTextField(28);
    private final JComboBox<RuleMode> defaultModeCombo = new JComboBox<>(RuleMode.values());
    private final JComboBox<RuleAction> defaultActionCombo = new JComboBox<>(RuleAction.values());
    private final JCheckBox includeStarterRuleCheck = new JCheckBox("Include starter audit rule", true);
    private final JLabel outputPathPreviewLabel = DialogFormHelper.createHintLabel(" ");
    private final JLabel errorLabel = new JLabel(" ");

    private ScaffoldResult result;

    public NewBundleDialog(Window owner, Path initialParentDir, BundleScaffolder scaffolder) {
        super(owner, "New ByteRules Bundle", ModalityType.APPLICATION_MODAL);
        this.scaffolder = scaffolder;
        if (initialParentDir != null) {
            parentDirField.setText(initialParentDir.toAbsolutePath().normalize().toString());
        }
        defaultModeCombo.setSelectedItem(RuleMode.SECURITY);
        defaultActionCombo.setSelectedItem(RuleAction.BLOCK);

        DialogFormHelper.setPlaceholder(parentDirField, "/path/to/bundles");
        DialogFormHelper.setPlaceholder(bundleIdField, "com.acme.security.guards");
        DialogFormHelper.setPlaceholder(nameField, "Acme Security Guards");
        DialogFormHelper.setPlaceholder(versionField, "1.0.0");
        DialogFormHelper.setPlaceholder(descriptionField, "Optional summary of what this bundle enforces");

        initLayout();
        wirePreviewListeners();
        updateOutputPathPreview();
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
        JPanel parentRow = new JPanel(new BorderLayout(6, 0));
        parentRow.add(parentDirField, BorderLayout.CENTER);
        JButton browseButton = new JButton("Browse...");
        browseButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                browseParentDirectory();
            }
        });
        parentRow.add(browseButton, BorderLayout.EAST);

        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Parent Directory:",
                parentRow,
                null,
                "<html>Directory where the new bundle folder will be created.</html>");
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Bundle ID:",
                bundleIdField,
                "Unique machine ID used in bundle.toml, rule IDs (bundleId:ruleId), audit logs, and folder name.",
                "<html><b>Bundle ID</b> is the stable machine identifier.<br>"
                        + "Allowed characters: letters, digits, <code>.</code>, <code>_</code>, <code>-</code>.<br>"
                        + "Example: <code>com.acme.security.guards</code></html>");
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Bundle Name:",
                nameField,
                "Human-friendly display title shown in Studio and dashboards (optional; defaults to Bundle ID).",
                "<html><b>Bundle Name</b> is purely for display.<br>"
                        + "If left blank, ByteRules Studio displays the Bundle ID instead.</html>");
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Version:",
                versionField,
                "Bundle version string, typically SemVer (e.g. 1.0.0).",
                "<html>Recorded in <code>bundle.toml</code> and surfaced in Studio and JMX status.</html>");
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Description:",
                descriptionField,
                null,
                "<html>Optional summary describing the policies included in this bundle.</html>");
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Default Mode:",
                defaultModeCombo,
                "SECURITY rules are always active; TEST rules only run when Test Mode is enabled.",
                "<html><b>SECURITY</b>: Always compiled and enforced.<br>"
                        + "<b>TEST</b>: Skipped unless <code>-Dbyterules.test.enabled=true</code> (or Studio Test Mode) is enabled.</html>");
        row = DialogFormHelper.addRowWithHelp(
                form,
                gbc,
                row,
                "Default Action:",
                defaultActionCombo,
                "AUDIT logs matches, BLOCK throws RuleBlockedException, INJECT simulates faults/overrides.",
                "<html><b>AUDIT</b>: Emit an audit event without interrupting execution.<br>"
                        + "<b>BLOCK</b>: Enforce policy by throwing <code>RuleBlockedException</code>.<br>"
                        + "<b>INJECT</b>: Fault-injection or return-value override rule.</html>");

        gbc.gridx = 1;
        gbc.gridy = row++;
        gbc.weightx = 1.0;
        form.add(includeStarterRuleCheck, gbc);

        gbc.gridx = 0;
        gbc.gridy = row++;
        gbc.gridwidth = 2;
        gbc.insets = new Insets(8, 4, 2, 4);
        form.add(outputPathPreviewLabel, gbc);

        Color errColor = UIManager.getColor("Component.error.focusedBorderColor");
        if (errColor == null) {
            errColor = new Color(198, 40, 40);
        }
        errorLabel.setForeground(errColor);
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 2;
        gbc.insets = new Insets(2, 4, 4, 4);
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
        JButton createButton = new JButton("Create Bundle");
        createButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                onCreate();
            }
        });
        buttons.add(cancelButton);
        buttons.add(createButton);
        add(buttons, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(createButton);
    }

    private void wirePreviewListeners() {
        DocumentListener listener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updateOutputPathPreview();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateOutputPathPreview();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updateOutputPathPreview();
            }
        };
        parentDirField.getDocument().addDocumentListener(listener);
        bundleIdField.getDocument().addDocumentListener(listener);
    }

    private void updateOutputPathPreview() {
        outputPathPreviewLabel.setText(
                formatOutputPathPreview(parentDirField.getText(), bundleIdField.getText()));
    }

    static String formatOutputPathPreview(String parentDirText, String bundleIdText) {
        String parent = "";
        if (parentDirText != null) {
            parent = parentDirText.trim();
        }
        String bundleId = "";
        if (bundleIdText != null) {
            bundleId = bundleIdText.trim();
        }
        if (parent.isEmpty()) {
            parent = "<parentDir>";
        }
        if (bundleId.isEmpty()) {
            bundleId = "<bundleId>";
        }
        try {
            Path resolved = Paths.get(parent).resolve(bundleId).resolve("bundle.toml").normalize();
            return "Will create: " + resolved.toString();
        } catch (InvalidPathException ex) {
            return "Will create: " + parent + File.separator + bundleId + File.separator + "bundle.toml";
        }
    }

    private void browseParentDirectory() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        String current = parentDirField.getText().trim();
        if (!current.isEmpty()) {
            File dir = new File(current);
            if (dir.exists()) {
                chooser.setCurrentDirectory(dir);
            }
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
            parentDirField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void onCreate() {
        String parentText = parentDirField.getText().trim();
        if (parentText.isEmpty()) {
            errorLabel.setText("Parent directory is required.");
            return;
        }
        Path parentPath = Paths.get(parentText);
        NewBundleRequest request = new NewBundleRequest(
                parentPath,
                bundleIdField.getText(),
                nameField.getText(),
                versionField.getText(),
                descriptionField.getText(),
                (RuleMode) defaultModeCombo.getSelectedItem(),
                (RuleAction) defaultActionCombo.getSelectedItem(),
                includeStarterRuleCheck.isSelected());
        try {
            result = scaffolder.createBundle(request);
            dispose();
        } catch (RuntimeException ex) {
            errorLabel.setText(ex.getMessage());
        }
    }

    public ScaffoldResult getResult() {
        return result;
    }

    public static ScaffoldResult showDialog(
            java.awt.Component parent,
            Path initialParentDir,
            BundleScaffolder scaffolder) {
        Window owner = null;
        if (parent != null) {
            owner = SwingUtilities.getWindowAncestor(parent);
        }
        NewBundleDialog dialog = new NewBundleDialog(owner, initialParentDir, scaffolder);
        dialog.setVisible(true);
        return dialog.getResult();
    }
}
