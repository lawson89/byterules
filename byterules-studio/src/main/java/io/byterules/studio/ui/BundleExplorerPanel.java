package io.byterules.studio.ui;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.studio.authoring.ValidationDiagnostic;
import io.byterules.studio.bundles.BundleEntry;
import io.byterules.studio.bundles.BundleExplorerService;
import io.byterules.studio.bundles.BundleTreeModelHelper;
import io.byterules.studio.bundles.BundleWorkspaceSnapshot;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.event.TreeSelectionListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Bundle Explorer & asynchronous validation tab.
 */
public final class BundleExplorerPanel extends JPanel {

    private static final Color ACTION_BLOCK_COLOR = new Color(220, 75, 75);
    private static final Color ACTION_AUDIT_COLOR = new Color(55, 145, 225);
    private static final Color ACTION_INJECT_COLOR = new Color(170, 105, 225);
    private static final Color STATUS_PASS_COLOR = new Color(46, 155, 86);
    private static final Color STATUS_ERROR_COLOR = new Color(210, 70, 70);

    private final BundleExplorerService explorerService;
    private final DefaultComboBoxModel<Path> rootPathsModel = new DefaultComboBoxModel<>();
    private final JComboBox<Path> rootPathsCombo = new JComboBox<>(rootPathsModel);
    private final JButton removeDirButton = new JButton("Remove Directory");
    private final JCheckBox testModeCheckbox = new JCheckBox("Test Mode");

    private final JTextField treeFilterField = new JTextField();
    private final DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode("Bundles");
    private final DefaultTreeModel treeModel = new DefaultTreeModel(rootNode);
    private final JTree bundleTree = new JTree(treeModel);

    private final BundleIconLoader iconLoader = new BundleIconLoader();
    private final JLabel inspectorIconLabel = new JLabel();
    private final JLabel inspectorTitleLabel = new JLabel("Summary");
    private final JButton editInAuthoringButton = new JButton("Edit in Authoring");
    private final JButton testRuleButton = new JButton("Test Rule...");
    private final JEditorPane detailsPane = new JEditorPane();
    private final RSyntaxTextArea sourcePreviewArea = new RSyntaxTextArea();
    private final RTextScrollPane sourceScroll;

    private final JPanel diagnosticsPanel = new JPanel(new BorderLayout(4, 2));
    private final JLabel validationStatusLabel = new JLabel("No bundles loaded");
    private final JButton toggleDiagnosticsButton = new JButton("Details");
    private final DiagnosticsTableModel diagnosticsTableModel = new DiagnosticsTableModel();
    private final JTable diagnosticsTable = new JTable(diagnosticsTableModel);
    private final JScrollPane diagnosticsTableScroll = new JScrollPane(diagnosticsTable);
    private boolean diagnosticsExpanded = false;

    private boolean darkTheme = false;
    private SwingWorker<BundleWorkspaceSnapshot, Void> activeWorker;
    private BundleWorkspaceSnapshot latestSnapshot;
    private Runnable stateChangeListener;
    private Consumer<BundleWorkspaceSnapshot> snapshotListener;
    private Consumer<Path> openFileListener;
    private Consumer<ValidationDiagnostic> openDiagnosticListener;
    private BiConsumer<Path, String> testRuleListener;
    private Runnable newBundleListener;
    private Runnable newRuleListener;

    public BundleExplorerPanel(List<Path> initialRoots, boolean initialTestMode) {
        this(new BundleExplorerService(), initialRoots, initialTestMode);
    }

    public BundleExplorerPanel(
            BundleExplorerService explorerService,
            List<Path> initialRoots,
            boolean initialTestMode) {
        this.explorerService = Objects.requireNonNull(explorerService, "explorerService must not be null");
        this.sourceScroll = new RTextScrollPane(sourcePreviewArea);
        setLayout(new BorderLayout(6, 6));
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        if (initialRoots != null) {
            for (Path root : initialRoots) {
                if (root != null) {
                    addRootPathIfAbsent(root);
                }
            }
        }
        testModeCheckbox.setSelected(initialTestMode);
        testModeCheckbox.setToolTipText(
                "<html>Include rules with <code>mode = \"TEST\"</code> during validation and dry-run testing.<br>"
                        + "When unchecked, TEST rules are skipped and summarized on each bundle node.</html>");

        DialogFormHelper.setPlaceholder(treeFilterField, "Filter bundles & rules (name, ID, action)...");
        DialogFormHelper.setClearButtonEnabled(treeFilterField, true);

        initLayout();
        wireEvents();
        refreshDirectoryControls();
        applyTheme(false);
        revalidateBundles();
    }

    private void initLayout() {
        JPanel controlBar = new JPanel(new GridBagLayout());
        controlBar.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.anchor = GridBagConstraints.WEST;

        gbc.gridx = 0;
        gbc.weightx = 0.0;
        gbc.fill = GridBagConstraints.NONE;
        gbc.insets = new Insets(0, 0, 0, 6);
        controlBar.add(new JLabel("Bundle Roots:"), gbc);

        rootPathsCombo.setPrototypeDisplayValue(new File("/path/to/byterules-bundles-directory").toPath());
        rootPathsCombo.setRenderer(new RootPathComboRenderer());
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(0, 0, 0, 6);
        controlBar.add(rootPathsCombo, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0.0;
        gbc.fill = GridBagConstraints.NONE;
        gbc.insets = new Insets(0, 0, 0, 8);
        controlBar.add(removeDirButton, gbc);

        gbc.gridx = 3;
        gbc.weightx = 0.0;
        gbc.fill = GridBagConstraints.NONE;
        gbc.insets = new Insets(0, 0, 0, 0);
        controlBar.add(testModeCheckbox, gbc);

        add(controlBar, BorderLayout.NORTH);

        JPanel treePanel = new JPanel(new BorderLayout(0, 4));
        treePanel.add(treeFilterField, BorderLayout.NORTH);

        bundleTree.setRootVisible(true);
        bundleTree.setShowsRootHandles(true);
        bundleTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        bundleTree.setCellRenderer(new BundleTreeCellRenderer());
        bundleTree.setRowHeight(0);
        JScrollPane treeScroll = new JScrollPane(bundleTree);
        treePanel.add(treeScroll, BorderLayout.CENTER);

        detailsPane.setEditable(false);
        detailsPane.setContentType("text/html");
        detailsPane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        JScrollPane detailsScroll = new JScrollPane(detailsPane);
        detailsScroll.setBorder(BorderFactory.createEmptyBorder());

        JPanel detailsHeader = new JPanel(new BorderLayout(6, 0));
        detailsHeader.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        JPanel titlePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        titlePanel.setOpaque(false);
        inspectorIconLabel.setVisible(false);
        inspectorTitleLabel.setFont(inspectorTitleLabel.getFont().deriveFont(Font.BOLD));
        titlePanel.add(inspectorIconLabel);
        titlePanel.add(inspectorTitleLabel);
        detailsHeader.add(titlePanel, BorderLayout.WEST);

        JPanel quickActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        quickActions.setOpaque(false);
        quickActions.add(editInAuthoringButton);
        quickActions.add(testRuleButton);
        detailsHeader.add(quickActions, BorderLayout.EAST);

        JPanel detailsContainer = new JPanel(new BorderLayout(0, 2));
        detailsContainer.setBorder(BorderFactory.createTitledBorder("Metadata & Rule Details"));
        detailsContainer.add(detailsHeader, BorderLayout.NORTH);
        detailsContainer.add(detailsScroll, BorderLayout.CENTER);

        sourcePreviewArea.setEditable(false);
        sourcePreviewArea.setCodeFoldingEnabled(false);
        sourcePreviewArea.setAntiAliasingEnabled(true);
        sourcePreviewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        sourceScroll.setLineNumbersEnabled(true);
        sourceScroll.setBorder(BorderFactory.createTitledBorder("Source Preview"));

        JSplitPane inspectorSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, detailsContainer, sourceScroll);
        inspectorSplit.setResizeWeight(0.46);
        inspectorSplit.setContinuousLayout(true);

        JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treePanel, inspectorSplit);
        mainSplit.setResizeWeight(0.34);
        mainSplit.setContinuousLayout(true);
        add(mainSplit, BorderLayout.CENTER);

        diagnosticsPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, resolveSeparatorColor()),
                BorderFactory.createEmptyBorder(3, 6, 3, 6)));

        JPanel diagHeader = new JPanel(new BorderLayout(8, 0));
        diagHeader.setOpaque(false);
        validationStatusLabel.setFont(validationStatusLabel.getFont().deriveFont(Font.BOLD));
        diagHeader.add(validationStatusLabel, BorderLayout.CENTER);
        toggleDiagnosticsButton.setMargin(new java.awt.Insets(1, 8, 1, 8));
        diagHeader.add(toggleDiagnosticsButton, BorderLayout.EAST);
        diagnosticsPanel.add(diagHeader, BorderLayout.NORTH);

        diagnosticsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        diagnosticsTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        diagnosticsTable.getColumnModel().getColumn(0).setPreferredWidth(70);
        diagnosticsTable.getColumnModel().getColumn(1).setPreferredWidth(180);
        diagnosticsTable.getColumnModel().getColumn(2).setPreferredWidth(55);
        diagnosticsTableScroll.setPreferredSize(new Dimension(200, 115));
        diagnosticsTableScroll.setVisible(false);
        diagnosticsPanel.add(diagnosticsTableScroll, BorderLayout.CENTER);

        add(diagnosticsPanel, BorderLayout.SOUTH);
    }

    private void wireEvents() {
        rootPathsCombo.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                updateRootPathTooltip();
            }
        });

        removeDirButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int selectedIndex = rootPathsCombo.getSelectedIndex();
                if (selectedIndex >= 0) {
                    rootPathsModel.removeElementAt(selectedIndex);
                    refreshDirectoryControls();
                    notifyStateChanged();
                    revalidateBundles();
                }
            }
        });

        testModeCheckbox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                notifyStateChanged();
                revalidateBundles();
            }
        });

        treeFilterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                rebuildTreeFromSnapshot();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                rebuildTreeFromSnapshot();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                rebuildTreeFromSnapshot();
            }
        });

        editInAuthoringButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                editSelectedNodeInAuthoring();
            }
        });

        testRuleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                testSelectedRule();
            }
        });

        toggleDiagnosticsButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                setDiagnosticsExpanded(!diagnosticsExpanded);
            }
        });

        diagnosticsTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = diagnosticsTable.rowAtPoint(e.getPoint());
                if (row >= 0) {
                    ValidationDiagnostic diag = diagnosticsTableModel.getAt(row);
                    if (diag != null && diag.getFilePath() != null && openDiagnosticListener != null) {
                        openDiagnosticListener.accept(diag);
                    }
                }
            }
        });

        bundleTree.addTreeSelectionListener(new TreeSelectionListener() {
            @Override
            public void valueChanged(TreeSelectionEvent e) {
                updateInspectorFromSelection();
                updateSelectionActionButtons();
            }
        });

        bundleTree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && !e.isPopupTrigger()) {
                    editSelectedNodeInAuthoring();
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                maybeShowTreePopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShowTreePopup(e);
            }
        });
        updateSelectionActionButtons();
    }

    private void setDiagnosticsExpanded(boolean expanded) {
        this.diagnosticsExpanded = expanded;
        diagnosticsTableScroll.setVisible(expanded);
        if (expanded) {
            toggleDiagnosticsButton.setText("Hide");
        } else {
            toggleDiagnosticsButton.setText("Details");
        }
        diagnosticsPanel.revalidate();
        diagnosticsPanel.repaint();
        revalidate();
    }

    private void maybeShowTreePopup(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        int row = bundleTree.getRowForLocation(e.getX(), e.getY());
        if (row >= 0) {
            bundleTree.setSelectionRow(row);
        }
        JPopupMenu popup = new JPopupMenu();
        JMenuItem editItem = new JMenuItem("Edit in Authoring");
        editItem.setEnabled(resolveSelectedEditableFile() != null);
        editItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent ev) {
                editSelectedNodeInAuthoring();
            }
        });
        JMenuItem testItem = new JMenuItem("Test Rule...");
        testItem.setEnabled(getSelectedRule() != null);
        testItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent ev) {
                testSelectedRule();
            }
        });
        JMenuItem addRuleItem = new JMenuItem("New Rule...");
        addRuleItem.setEnabled(newRuleListener != null);
        addRuleItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent ev) {
                if (newRuleListener != null) {
                    newRuleListener.run();
                }
            }
        });
        popup.add(editItem);
        popup.add(testItem);
        popup.addSeparator();
        popup.add(addRuleItem);
        popup.show(bundleTree, e.getX(), e.getY());
    }

    public void addDirectoryViaChooser() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Select Bundle Directory");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);

        Path current = (Path) rootPathsCombo.getSelectedItem();
        if (current != null && current.toFile().exists()) {
            chooser.setCurrentDirectory(current.toFile());
        }

        int result = chooser.showOpenDialog(this);
        if (result == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
            Path selectedPath = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
            addRootPathIfAbsent(selectedPath);
            rootPathsCombo.setSelectedItem(selectedPath);
            refreshDirectoryControls();
            notifyStateChanged();
            revalidateBundles();
        }
    }

    private void addRootPathIfAbsent(Path path) {
        Path normalized = path.toAbsolutePath().normalize();
        for (int i = 0; i < rootPathsModel.getSize(); i++) {
            if (normalized.equals(rootPathsModel.getElementAt(i))) {
                return;
            }
        }
        rootPathsModel.addElement(normalized);
    }

    private void refreshDirectoryControls() {
        removeDirButton.setEnabled(rootPathsModel.getSize() > 0);
        updateRootPathTooltip();
    }

    private void updateRootPathTooltip() {
        Object selected = rootPathsCombo.getSelectedItem();
        if (selected != null) {
            rootPathsCombo.setToolTipText(selected.toString());
        } else {
            rootPathsCombo.setToolTipText(null);
        }
    }

    public void revalidateBundles() {
        if (activeWorker != null && !activeWorker.isDone()) {
            activeWorker.cancel(true);
        }

        final List<Path> roots = getRootPaths();
        final boolean testMode = isTestModeEnabled();
        validationStatusLabel.setText("Validating...");
        validationStatusLabel.setForeground(UIManager.getColor("Label.foreground"));

        SwingWorker<BundleWorkspaceSnapshot, Void> worker = new SwingWorker<BundleWorkspaceSnapshot, Void>() {
            @Override
            protected BundleWorkspaceSnapshot doInBackground() {
                return explorerService.loadAndValidate(roots, testMode);
            }

            @Override
            protected void done() {
                if (isCancelled()) {
                    return;
                }
                try {
                    BundleWorkspaceSnapshot snapshot = get();
                    applySnapshot(snapshot);
                } catch (Exception ex) {
                    validationStatusLabel.setText("Validation Failed: " + ex.getMessage());
                    validationStatusLabel.setForeground(STATUS_ERROR_COLOR);
                    List<ValidationDiagnostic> list = new ArrayList<>();
                    list.add(new ValidationDiagnostic(
                            ValidationDiagnostic.Severity.ERROR,
                            null,
                            1,
                            1,
                            "Unexpected error during bundle validation: " + ex.getMessage()));
                    diagnosticsTableModel.setDiagnostics(list);
                    setDiagnosticsExpanded(true);
                }
            }
        };
        activeWorker = worker;
        worker.execute();
    }

    private void applySnapshot(BundleWorkspaceSnapshot snapshot) {
        this.latestSnapshot = snapshot;
        iconLoader.clearCache();
        rebuildTreeFromSnapshot();

        List<ValidationDiagnostic> diagnostics = BundleTreeModelHelper.collectDiagnostics(snapshot);
        diagnosticsTableModel.setDiagnostics(diagnostics);

        if (snapshot.getRootPaths().isEmpty()) {
            validationStatusLabel.setText("No bundle directories configured — click Open Bundle Directory to begin");
            validationStatusLabel.setForeground(DialogFormHelper.resolveMutedForeground());
            setDiagnosticsExpanded(false);
            toggleDiagnosticsButton.setEnabled(false);
        } else if (snapshot.isOverallValid()) {
            validationStatusLabel.setText(BundleTreeModelHelper.formatWorkspaceStatusSummary(snapshot));
            validationStatusLabel.setForeground(STATUS_PASS_COLOR);
            toggleDiagnosticsButton.setEnabled(false);
            setDiagnosticsExpanded(false);
        } else {
            validationStatusLabel.setText(BundleTreeModelHelper.formatWorkspaceStatusSummary(snapshot));
            validationStatusLabel.setForeground(STATUS_ERROR_COLOR);
            toggleDiagnosticsButton.setEnabled(!diagnostics.isEmpty());
            setDiagnosticsExpanded(!diagnostics.isEmpty());
        }

        updateInspectorFromSelection();
        updateSelectionActionButtons();
        if (snapshotListener != null) {
            snapshotListener.accept(snapshot);
        }
    }

    private void rebuildTreeFromSnapshot() {
        rootNode.removeAllChildren();
        String query = treeFilterField.getText();
        String normalizedQuery = "";
        if (query != null) {
            normalizedQuery = query.trim();
        }
        if (latestSnapshot != null) {
            for (BundleEntry entry : latestSnapshot.getEntries()) {
                if (!BundleTreeModelHelper.matchesBundleFilter(entry, normalizedQuery)) {
                    continue;
                }
                DefaultMutableTreeNode bundleNode = new DefaultMutableTreeNode(new BundleTreeNode(entry));
                RuleBundle bundle = entry.getBundle();
                if (bundle != null && bundle.getRules() != null) {
                    boolean bundleMetaMatches = BundleTreeModelHelper.matchesBundleHeader(entry, normalizedQuery);
                    for (RuleDefinition rule : bundle.getRules()) {
                        if (normalizedQuery.isEmpty()
                                || bundleMetaMatches
                                || BundleTreeModelHelper.matchesRuleFilter(rule, normalizedQuery)) {
                            bundleNode.add(new DefaultMutableTreeNode(new RuleTreeNode(entry, rule)));
                        }
                    }
                }
                rootNode.add(bundleNode);
            }
        }
        treeModel.reload();
        for (int i = 0; i < bundleTree.getRowCount(); i++) {
            bundleTree.expandRow(i);
        }
    }

    private void updateInspectorFromSelection() {
        Object selected = bundleTree.getLastSelectedPathComponent();
        if (!(selected instanceof DefaultMutableTreeNode)) {
            inspectorIconLabel.setIcon(null);
            inspectorIconLabel.setVisible(false);
            inspectorTitleLabel.setText("Summary");
            detailsPane.setText(wrapHtmlBody(
                    "<p style='color:" + mutedHex() + ";margin:8px;'>Select a bundle or rule in the tree to inspect its metadata and source.</p>"));
            sourcePreviewArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
            sourcePreviewArea.setText("");
            return;
        }

        Object userObject = ((DefaultMutableTreeNode) selected).getUserObject();
        if (userObject instanceof BundleTreeNode) {
            BundleEntry entry = ((BundleTreeNode) userObject).entry;
            Icon bundleIcon = iconLoader.loadBundleIcon(entry, BundleIconLoader.INSPECTOR_ICON_SIZE, darkTheme);
            inspectorIconLabel.setIcon(bundleIcon);
            inspectorIconLabel.setVisible(bundleIcon != null);
            String title = entry.getDisplayName();
            if (entry.getBundle() != null && entry.getBundle().getMetadata() != null) {
                BundleMetadata meta = entry.getBundle().getMetadata();
                if (meta.getName() != null && !meta.getName().trim().isEmpty()) {
                    title = meta.getName();
                } else if (meta.getId() != null && !meta.getId().trim().isEmpty()) {
                    title = meta.getId();
                }
            }
            inspectorTitleLabel.setText(title);
            detailsPane.setText(formatBundleHtml(entry));
            detailsPane.setCaretPosition(0);
            Path manifest = entry.getManifestPath();
            if (manifest != null) {
                sourcePreviewArea.setSyntaxEditingStyle(EditorThemeSupport.syntaxStyleForPath(manifest));
            } else {
                sourcePreviewArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_INI);
            }
            sourcePreviewArea.setText(entry.getManifestPreview());
            sourcePreviewArea.setCaretPosition(0);
        } else if (userObject instanceof RuleTreeNode) {
            RuleTreeNode ruleNode = (RuleTreeNode) userObject;
            inspectorIconLabel.setIcon(null);
            inspectorIconLabel.setVisible(false);
            inspectorTitleLabel.setText(ruleNode.rule.getId());
            detailsPane.setText(formatRuleHtml(ruleNode.rule));
            detailsPane.setCaretPosition(0);
            HandlerSource hs = ruleNode.rule.getHandlerSource();
            if (hs != null && hs.getType() == HandlerSourceType.JEXL_EXPR) {
                sourcePreviewArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JAVASCRIPT);
            } else if (hs != null && hs.getResolvedPath() != null) {
                sourcePreviewArea.setSyntaxEditingStyle(EditorThemeSupport.syntaxStyleForPath(hs.getResolvedPath()));
            } else {
                sourcePreviewArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
            }
            sourcePreviewArea.setText(BundleExplorerService.readSourcePreview(hs));
            sourcePreviewArea.setCaretPosition(0);
        } else {
            inspectorIconLabel.setIcon(null);
            inspectorIconLabel.setVisible(false);
            inspectorTitleLabel.setText("Summary");
            detailsPane.setText(wrapHtmlBody(
                    "<p style='margin:8px;'>Configured Bundle Roots: <b>" + rootPathsModel.getSize() + "</b></p>"));
            sourcePreviewArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
            sourcePreviewArea.setText("");
        }
    }

    private String formatBundleHtml(BundleEntry entry) {
        StringBuilder body = new StringBuilder();
        RuleBundle bundle = entry.getBundle();
        BundleMetadata m = null;
        if (bundle != null) {
            m = bundle.getMetadata();
        }
        String title = entry.getDisplayName();
        if (m != null && m.getName() != null && !m.getName().trim().isEmpty()) {
            title = m.getName();
        }
        body.append("<div style='font-size:13pt;font-weight:bold;margin-bottom:4px;'>")
                .append(DialogFormHelper.escapeHtml(title))
                .append("</div>");

        body.append("<div style='margin-bottom:8px;'>");
        if (entry.isValid()) {
            body.append(pillHtml("VALID", "#2E9B56", "#FFFFFF"));
        } else {
            body.append(pillHtml("ERROR", "#DC4B4B", "#FFFFFF"));
        }
        if (m != null) {
            body.append(" ");
            if (m.isEnabled()) {
                body.append(pillHtml("ENABLED", "#3791E1", "#FFFFFF"));
            } else {
                body.append(pillHtml("DISABLED", "#7A7A7A", "#FFFFFF"));
            }
            if (m.getDefaultMode() != null) {
                body.append(" ").append(pillHtml(m.getDefaultMode().name(), "#607D8B", "#FFFFFF"));
            }
            if (m.getEffectiveDefaultAction() != null) {
                body.append(" ").append(actionPillHtml(m.getEffectiveDefaultAction()));
            }
        }
        body.append("</div>");

        if (!entry.isValid() && entry.getErrorMessage() != null && !entry.getErrorMessage().trim().isEmpty()) {
            body.append("<div style='color:#DC4B4B;margin-bottom:8px;'><b>Error:</b> ")
                    .append(DialogFormHelper.escapeHtml(entry.getErrorMessage()))
                    .append("</div>");
        }

        if (m != null && m.getDescription() != null && !m.getDescription().trim().isEmpty()) {
            body.append("<div style='margin-bottom:8px;'>")
                    .append(DialogFormHelper.escapeHtml(m.getDescription()))
                    .append("</div>");
        }

        body.append("<table cellpadding='2' cellspacing='0' style='width:100%;'>");
        if (m != null) {
            appendKvRow(body, "ID", m.getId());
            appendKvRow(body, "Version", m.getVersion());
            appendKvRow(body, "Category", m.getCategory());
            if (m.getTags() != null && !m.getTags().isEmpty()) {
                appendKvRow(body, "Tags", joinStrings(m.getTags()));
            }
            appendKvRow(body, "Author", m.getAuthor());
            appendKvRow(body, "License", m.getLicense());
            if (m.getIcon() != null && !m.getIcon().trim().isEmpty()) {
                appendKvRow(body, "Icon", m.getIcon());
            }
            if (m.getJexlAllow() != null && !m.getJexlAllow().isEmpty()) {
                appendKvRow(body, "JEXL Allow", joinStrings(m.getJexlAllow()));
            }
        }
        if (bundle != null) {
            appendKvRow(body, "Rules", BundleTreeModelHelper.formatRuleCountSummary(bundle));
        }
        if (entry.getManifestPath() != null) {
            appendKvRow(body, "Manifest", entry.getManifestPath().toString());
        } else if (entry.getSourcePath() != null) {
            appendKvRow(body, "Path", entry.getSourcePath().toString());
        }
        body.append("</table>");

        if (bundle != null && !bundle.getSkippedRules().isEmpty()) {
            body.append("<div style='margin-top:10px;padding:6px 8px;border:1px solid #C88A2E;'>");
            body.append("<b>Skipped TEST Rules (").append(bundle.getSkippedRules().size()).append(")</b><br>");
            body.append("<span style='color:").append(mutedHex()).append(";'>");
            body.append("Enable <b>Test Mode</b> above to compile and test these rules:</span><ul style='margin:4px 0 2px 16px;'>");
            for (RuleDefinition skipped : bundle.getSkippedRules()) {
                body.append("<li><code>").append(DialogFormHelper.escapeHtml(skipped.getId())).append("</code>");
                if (skipped.getAction() != null) {
                    body.append(" (").append(DialogFormHelper.escapeHtml(skipped.getAction().name())).append(")");
                }
                body.append("</li>");
            }
            body.append("</ul></div>");
        }
        return wrapHtmlBody(body.toString());
    }

    private String formatRuleHtml(RuleDefinition rule) {
        StringBuilder body = new StringBuilder();
        body.append("<div style='font-size:13pt;font-weight:bold;margin-bottom:4px;'>")
                .append(DialogFormHelper.escapeHtml(rule.getId()))
                .append("</div>");

        body.append("<div style='margin-bottom:8px;'>");
        if (rule.getAction() != null) {
            body.append(actionPillHtml(rule.getAction())).append(" ");
        }
        if (rule.getWhen() != null) {
            body.append(pillHtml(rule.getWhen().name(), "#607D8B", "#FFFFFF")).append(" ");
        }
        if (rule.getMode() != null) {
            body.append(pillHtml(rule.getMode().name(), "#546E7A", "#FFFFFF")).append(" ");
        }
        if (rule.isEnabled()) {
            body.append(pillHtml("ENABLED", "#2E9B56", "#FFFFFF"));
        } else {
            body.append(pillHtml("DISABLED", "#7A7A7A", "#FFFFFF"));
        }
        body.append("</div>");

        if (rule.getEffectiveMessage() != null && !rule.getEffectiveMessage().trim().isEmpty()) {
            body.append("<div style='margin-bottom:8px;'>")
                    .append(DialogFormHelper.escapeHtml(rule.getEffectiveMessage()))
                    .append("</div>");
        }

        body.append("<table cellpadding='2' cellspacing='0' style='width:100%;'>");
        appendKvRow(body, "Qualified ID", rule.getQualifiedId());
        TargetMatcherSpec t = rule.getTarget();
        if (t != null) {
            if (t.hasClasses()) {
                appendKvRow(body, "Classes", joinStrings(t.getClasses()));
            }
            if (t.hasSupertype()) {
                appendKvRow(body, "Supertype", t.getSupertype());
            }
            if (t.hasClassRegex()) {
                appendKvRow(body, "Class Regex", t.getClassRegex());
            }
            if (t.getMethods() != null && !t.getMethods().isEmpty()) {
                appendKvRow(body, "Methods", joinStrings(t.getMethods()));
            }
            if (t.hasParams()) {
                appendKvRow(body, "Params", joinStrings(t.getParams()));
            }
        }
        HandlerSource hs = rule.getHandlerSource();
        if (hs != null) {
            appendKvRow(body, "Handler Type", String.valueOf(hs.getType()));
            if (hs.getRawValue() != null && !hs.getRawValue().trim().isEmpty()) {
                appendKvRow(body, "Handler", hs.getRawValue());
            }
            if (hs.getResolvedPath() != null) {
                appendKvRow(body, "File", hs.getResolvedPath().toString());
            }
        }
        body.append("</table>");
        return wrapHtmlBody(body.toString());
    }

    private String wrapHtmlBody(String innerHtml) {
        String fg = DialogFormHelper.toHexColor(UIManager.getColor("Label.foreground"), "#222222");
        String bg = DialogFormHelper.toHexColor(UIManager.getColor("TextArea.background"), "#FFFFFF");
        if (darkTheme) {
            fg = DialogFormHelper.toHexColor(UIManager.getColor("Label.foreground"), "#E6E6E6");
            bg = DialogFormHelper.toHexColor(UIManager.getColor("TextArea.background"), "#2B2D30");
        }
        return "<html><body style='font-family:sans-serif;font-size:11pt;color:" + fg
                + ";background-color:" + bg + ";padding:6px 8px;'>"
                + innerHtml + "</body></html>";
    }

    private void appendKvRow(StringBuilder sb, String label, String value) {
        if (value == null || value.trim().isEmpty()) {
            return;
        }
        sb.append("<tr><td style='color:").append(mutedHex())
                .append(";white-space:nowrap;padding-right:10px;vertical-align:top;'><b>")
                .append(DialogFormHelper.escapeHtml(label))
                .append("</b></td><td style='vertical-align:top;'>")
                .append(DialogFormHelper.escapeHtml(value))
                .append("</td></tr>");
    }

    private String mutedHex() {
        return DialogFormHelper.toHexColor(DialogFormHelper.resolveMutedForeground(), "#787878");
    }

    private static String pillHtml(String text, String bgHex, String fgHex) {
        return "<span style='background-color:" + bgHex + ";color:" + fgHex
                + ";font-size:9pt;font-weight:bold;padding:1px 5px;'>&nbsp;"
                + DialogFormHelper.escapeHtml(text) + "&nbsp;</span>";
    }

    private static String actionPillHtml(RuleAction action) {
        if (action == RuleAction.BLOCK) {
            return pillHtml("BLOCK", DialogFormHelper.toHexColor(ACTION_BLOCK_COLOR, "#DC4B4B"), "#FFFFFF");
        }
        if (action == RuleAction.INJECT) {
            return pillHtml("INJECT", DialogFormHelper.toHexColor(ACTION_INJECT_COLOR, "#AA69E1"), "#FFFFFF");
        }
        return pillHtml("AUDIT", DialogFormHelper.toHexColor(ACTION_AUDIT_COLOR, "#3791E1"), "#FFFFFF");
    }

    private static String joinStrings(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(items.get(i));
        }
        return sb.toString();
    }

    private static Color resolveSeparatorColor() {
        Color sep = UIManager.getColor("Separator.foreground");
        if (sep == null) {
            sep = new Color(180, 180, 180);
        }
        return sep;
    }

    public void applyTheme(boolean darkTheme) {
        this.darkTheme = darkTheme;
        iconLoader.clearCache();
        EditorThemeSupport.applyTheme(sourcePreviewArea, darkTheme);
        diagnosticsPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, resolveSeparatorColor()),
                BorderFactory.createEmptyBorder(3, 6, 3, 6)));
        updateInspectorFromSelection();
        bundleTree.repaint();
    }

    public List<Path> getRootPaths() {
        List<Path> paths = new ArrayList<>(rootPathsModel.getSize());
        for (int i = 0; i < rootPathsModel.getSize(); i++) {
            paths.add(rootPathsModel.getElementAt(i));
        }
        return Collections.unmodifiableList(paths);
    }

    public boolean isTestModeEnabled() {
        return testModeCheckbox.isSelected();
    }

    public void addBundleRootAndRevalidate(Path bundlePath) {
        if (bundlePath == null) {
            return;
        }
        Path normalized = bundlePath.toAbsolutePath().normalize();
        addRootPathIfAbsent(normalized);
        rootPathsCombo.setSelectedItem(normalized);
        refreshDirectoryControls();
        notifyStateChanged();
        revalidateBundles();
    }

    public BundleWorkspaceSnapshot getLatestSnapshot() {
        return latestSnapshot;
    }

    public Path getSelectedBundleDirectory() {
        Object selected = bundleTree.getLastSelectedPathComponent();
        if (!(selected instanceof DefaultMutableTreeNode)) {
            return null;
        }
        Object userObject = ((DefaultMutableTreeNode) selected).getUserObject();
        if (userObject instanceof BundleTreeNode) {
            return ((BundleTreeNode) userObject).entry.getSourcePath();
        }
        if (userObject instanceof RuleTreeNode) {
            return ((RuleTreeNode) userObject).parentEntry.getSourcePath();
        }
        return null;
    }

    public RuleDefinition getSelectedRule() {
        Object selected = bundleTree.getLastSelectedPathComponent();
        if (!(selected instanceof DefaultMutableTreeNode)) {
            return null;
        }
        Object userObject = ((DefaultMutableTreeNode) selected).getUserObject();
        if (userObject instanceof RuleTreeNode) {
            return ((RuleTreeNode) userObject).rule;
        }
        return null;
    }

    private Path resolveSelectedEditableFile() {
        Object selected = bundleTree.getLastSelectedPathComponent();
        if (!(selected instanceof DefaultMutableTreeNode)) {
            return null;
        }
        Object userObject = ((DefaultMutableTreeNode) selected).getUserObject();
        if (userObject instanceof BundleTreeNode) {
            BundleEntry entry = ((BundleTreeNode) userObject).entry;
            if (entry.getManifestPath() != null) {
                return entry.getManifestPath();
            }
            if (entry.getSourcePath() != null) {
                return entry.getSourcePath().resolve("bundle.toml");
            }
            return null;
        }
        if (userObject instanceof RuleTreeNode) {
            RuleTreeNode ruleNode = (RuleTreeNode) userObject;
            HandlerSource hs = ruleNode.rule.getHandlerSource();
            if (hs != null && (hs.getType() == HandlerSourceType.JAVA_FILE
                    || hs.getType() == HandlerSourceType.JEXL_SCRIPT)
                    && hs.getResolvedPath() != null) {
                return hs.getResolvedPath();
            }
            if (ruleNode.parentEntry.getManifestPath() != null) {
                return ruleNode.parentEntry.getManifestPath();
            }
            if (ruleNode.parentEntry.getSourcePath() != null) {
                return ruleNode.parentEntry.getSourcePath().resolve("bundle.toml");
            }
        }
        return null;
    }

    private void editSelectedNodeInAuthoring() {
        Path file = resolveSelectedEditableFile();
        if (file != null && openFileListener != null) {
            openFileListener.accept(file);
        }
    }

    private void testSelectedRule() {
        RuleDefinition rule = getSelectedRule();
        Path bundleDir = getSelectedBundleDirectory();
        if (rule != null && testRuleListener != null) {
            testRuleListener.accept(bundleDir, rule.getQualifiedId());
        }
    }

    private void updateSelectionActionButtons() {
        editInAuthoringButton.setEnabled(resolveSelectedEditableFile() != null);
        testRuleButton.setEnabled(getSelectedRule() != null);
    }

    public void setStateChangeListener(Runnable stateChangeListener) {
        this.stateChangeListener = stateChangeListener;
    }

    public void setSnapshotListener(Consumer<BundleWorkspaceSnapshot> snapshotListener) {
        this.snapshotListener = snapshotListener;
    }

    public void setOpenFileListener(Consumer<Path> openFileListener) {
        this.openFileListener = openFileListener;
    }

    public void setOpenDiagnosticListener(Consumer<ValidationDiagnostic> openDiagnosticListener) {
        this.openDiagnosticListener = openDiagnosticListener;
    }

    public void setTestRuleListener(BiConsumer<Path, String> testRuleListener) {
        this.testRuleListener = testRuleListener;
    }

    public void setNewBundleListener(Runnable newBundleListener) {
        this.newBundleListener = newBundleListener;
    }

    public void setNewRuleListener(Runnable newRuleListener) {
        this.newRuleListener = newRuleListener;
    }

    private void notifyStateChanged() {
        if (stateChangeListener != null) {
            stateChangeListener.run();
        }
    }

    private static final class BundleTreeNode {
        private final BundleEntry entry;

        private BundleTreeNode(BundleEntry entry) {
            this.entry = entry;
        }

        @Override
        public String toString() {
            RuleBundle bundle = entry.getBundle();
            if (bundle == null || bundle.getMetadata() == null) {
                return entry.getDisplayName();
            }
            BundleMetadata m = bundle.getMetadata();
            if (m.getName() != null && !m.getName().trim().isEmpty()) {
                return m.getName();
            }
            return m.getId();
        }
    }

    private static final class RuleTreeNode {
        private final BundleEntry parentEntry;
        private final RuleDefinition rule;

        private RuleTreeNode(BundleEntry parentEntry, RuleDefinition rule) {
            this.parentEntry = parentEntry;
            this.rule = rule;
        }

        @Override
        public String toString() {
            return rule.getId();
        }
    }

    private final class BundleTreeCellRenderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(
                JTree tree,
                Object value,
                boolean sel,
                boolean expanded,
                boolean leaf,
                int row,
                boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
            if (!(value instanceof DefaultMutableTreeNode)) {
                return this;
            }
            Object userObject = ((DefaultMutableTreeNode) value).getUserObject();
            String muted = DialogFormHelper.toHexColor(DialogFormHelper.resolveMutedForeground(), "#787878");
            if (userObject instanceof BundleTreeNode) {
                BundleEntry entry = ((BundleTreeNode) userObject).entry;
                setIcon(iconLoader.loadBundleIcon(entry, BundleIconLoader.TREE_ICON_SIZE, darkTheme));
                RuleBundle bundle = entry.getBundle();
                if (bundle == null || bundle.getMetadata() == null) {
                    if (sel) {
                        setText("<html><b>[ERROR]</b> " + DialogFormHelper.escapeHtml(entry.getDisplayName()) + "</html>");
                    } else {
                        setText("<html><span style='color:#DC4B4B;'><b>[ERROR]</b></span> "
                                + DialogFormHelper.escapeHtml(entry.getDisplayName()) + "</html>");
                    }
                    return this;
                }
                BundleMetadata m = bundle.getMetadata();
                String displayName = m.getId();
                if (m.getName() != null && !m.getName().trim().isEmpty()) {
                    displayName = m.getName();
                }
                String summary = BundleTreeModelHelper.formatRuleCountSummary(bundle);
                String statusHtml;
                if (!entry.isValid()) {
                    statusHtml = "<span style='color:#DC4B4B;'><b>ERROR</b></span>";
                } else if (!m.isEnabled()) {
                    statusHtml = "<span style='color:" + muted + ";'>disabled</span>";
                } else {
                    statusHtml = "<span style='color:#2E9B56;'>OK</span>";
                }
                if (sel) {
                    setText("<html><b>" + DialogFormHelper.escapeHtml(displayName) + "</b> "
                            + DialogFormHelper.escapeHtml(m.getId() + " v" + m.getVersion())
                            + " &middot; " + DialogFormHelper.escapeHtml(summary) + "</html>");
                } else {
                    setText("<html><b>" + DialogFormHelper.escapeHtml(displayName) + "</b> "
                            + "<span style='color:" + muted + ";'>"
                            + DialogFormHelper.escapeHtml(m.getId() + " v" + m.getVersion())
                            + " &middot; " + DialogFormHelper.escapeHtml(summary)
                            + "</span> &middot; " + statusHtml + "</html>");
                }
            } else if (userObject instanceof RuleTreeNode) {
                setIcon(null);
                RuleTreeNode ruleNode = (RuleTreeNode) userObject;
                RuleDefinition rule = ruleNode.rule;
                String actionName = "AUDIT";
                String actionColor = DialogFormHelper.toHexColor(ACTION_AUDIT_COLOR, "#3791E1");
                if (rule.getAction() == RuleAction.BLOCK) {
                    actionName = "BLOCK";
                    actionColor = DialogFormHelper.toHexColor(ACTION_BLOCK_COLOR, "#DC4B4B");
                } else if (rule.getAction() == RuleAction.INJECT) {
                    actionName = "INJECT";
                    actionColor = DialogFormHelper.toHexColor(ACTION_INJECT_COLOR, "#AA69E1");
                }
                String disabledSuffix = "";
                if (!rule.isEnabled()) {
                    disabledSuffix = " <span style='color:" + muted + ";'>[disabled]</span>";
                }
                if (sel) {
                    setText("<html>[" + actionName + "] "
                            + DialogFormHelper.escapeHtml(rule.getId())
                            + " (" + DialogFormHelper.escapeHtml(String.valueOf(rule.getWhen())) + ")</html>");
                } else {
                    setText("<html><span style='color:" + actionColor + ";'><b>[" + actionName + "]</b></span> "
                            + DialogFormHelper.escapeHtml(rule.getId())
                            + " <span style='color:" + muted + ";'>("
                            + DialogFormHelper.escapeHtml(String.valueOf(rule.getWhen()))
                            + ", " + DialogFormHelper.escapeHtml(String.valueOf(rule.getHandlerSource().getType()))
                            + ")</span>" + disabledSuffix + "</html>");
                }
            }
            return this;
        }
    }

    private static final class DiagnosticsTableModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"Severity", "File", "Line", "Message"};
        private final List<ValidationDiagnostic> rows = new ArrayList<>();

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
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            ValidationDiagnostic d = rows.get(rowIndex);
            if (columnIndex == 0) {
                return d.getSeverity();
            }
            if (columnIndex == 1) {
                if (d.getFilePath() != null && d.getFilePath().getFileName() != null) {
                    return d.getFilePath().getFileName().toString();
                }
                return "-";
            }
            if (columnIndex == 2) {
                return Integer.valueOf(d.getLine());
            }
            return d.getMessage();
        }
    }

    private static final class RootPathComboRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(
                JList<?> list,
                Object value,
                int index,
                boolean isSelected,
                boolean cellHasFocus) {
            Component comp = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value != null) {
                setToolTipText(value.toString());
            } else {
                setToolTipText(null);
            }
            return comp;
        }
    }
}
