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
        initLayout();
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

        addRow(form, gbc, row++, "Parent Directory:", parentRow);
        addRow(form, gbc, row++, "Bundle ID:", bundleIdField);
        addRow(form, gbc, row++, "Bundle Name:", nameField);
        addRow(form, gbc, row++, "Version:", versionField);
        addRow(form, gbc, row++, "Description:", descriptionField);
        addRow(form, gbc, row++, "Default Mode:", defaultModeCombo);
        addRow(form, gbc, row++, "Default Action:", defaultActionCombo);

        gbc.gridx = 1;
        gbc.gridy = row++;
        gbc.weightx = 1.0;
        form.add(includeStarterRuleCheck, gbc);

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
