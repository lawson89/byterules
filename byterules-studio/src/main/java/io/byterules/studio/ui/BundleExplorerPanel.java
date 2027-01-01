package io.byterules.studio.ui;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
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
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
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
    private final DiagnosticsTableModel diagnosticsTableModel = new DiagnosticsTableModel(false);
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

    /** Creates a bundle explorer panel using a default {@link BundleExplorerService}. */
    public BundleExplorerPanel(List<Path> initialRoots, boolean initialTestMode) {
        this(new BundleExplorerService(), initialRoots, initialTestMode);
    }

    /**
     * Creates a bundle explorer panel with an explicit validation service, initial roots, and
     * test-mode flag.
     *
     * @param explorerService validation service
     * @param initialRoots initial bundle directories or manifests
     * @param initialTestMode whether test-mode rules start enabled
     */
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
        bundleTree.setCellRenderer(new BundleTreeCellRenderer(iconLoader, () -> darkTheme));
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
                BorderFactory.createMatteBorder(1, 0, 0, 0, StudioThemeColors.resolveSeparatorColor()),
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

    JPopupMenu buildTreePopupMenu() {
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
        JMenuItem addBundleItem = new JMenuItem("New Bundle...");
        addBundleItem.setEnabled(newBundleListener != null);
        addBundleItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent ev) {
                if (newBundleListener != null) {
                    newBundleListener.run();
                }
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
        popup.add(addBundleItem);
        popup.add(addRuleItem);
        return popup;
    }

    private void maybeShowTreePopup(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        int row = bundleTree.getRowForLocation(e.getX(), e.getY());
        if (row >= 0) {
            bundleTree.setSelectionRow(row);
        }
        JPopupMenu popup = buildTreePopupMenu();
        popup.show(bundleTree, e.getX(), e.getY());
    }

    /** Opens a directory chooser to add a bundle directory or manifest root and revalidate. */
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

    /** Re-scans and re-validates all configured bundle roots asynchronously. */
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
                    validationStatusLabel.setForeground(StudioThemeColors.STATUS_ERROR_COLOR);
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
            validationStatusLabel.setForeground(StudioThemeColors.STATUS_PASS_COLOR);
            toggleDiagnosticsButton.setEnabled(false);
            setDiagnosticsExpanded(false);
        } else {
            validationStatusLabel.setText(BundleTreeModelHelper.formatWorkspaceStatusSummary(snapshot));
            validationStatusLabel.setForeground(StudioThemeColors.STATUS_ERROR_COLOR);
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
                DefaultMutableTreeNode bundleNode = new DefaultMutableTreeNode(new BundleTreeNodes.BundleTreeNode(entry));
                RuleBundle bundle = entry.getBundle();
                if (bundle != null && bundle.getRules() != null) {
                    boolean bundleMetaMatches = BundleTreeModelHelper.matchesBundleHeader(entry, normalizedQuery);
                    for (RuleDefinition rule : bundle.getRules()) {
                        if (normalizedQuery.isEmpty()
                                || bundleMetaMatches
                                || BundleTreeModelHelper.matchesRuleFilter(rule, normalizedQuery)) {
                            bundleNode.add(new DefaultMutableTreeNode(new BundleTreeNodes.RuleTreeNode(entry, rule)));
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
            detailsPane.setText(BundleInspectorHtmlFormatter.formatEmptySelectionHtml(darkTheme));
            sourcePreviewArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
            sourcePreviewArea.setText("");
            return;
        }

        Object userObject = ((DefaultMutableTreeNode) selected).getUserObject();
        if (userObject instanceof BundleTreeNodes.BundleTreeNode) {
            BundleEntry entry = ((BundleTreeNodes.BundleTreeNode) userObject).entry;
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
            detailsPane.setText(BundleInspectorHtmlFormatter.formatBundleHtml(entry, darkTheme));
            detailsPane.setCaretPosition(0);
            Path manifest = entry.getManifestPath();
            if (manifest != null) {
                sourcePreviewArea.setSyntaxEditingStyle(EditorThemeSupport.syntaxStyleForPath(manifest));
            } else {
                sourcePreviewArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_INI);
            }
            sourcePreviewArea.setText(entry.getManifestPreview());
            sourcePreviewArea.setCaretPosition(0);
        } else if (userObject instanceof BundleTreeNodes.RuleTreeNode) {
            BundleTreeNodes.RuleTreeNode ruleNode = (BundleTreeNodes.RuleTreeNode) userObject;
            inspectorIconLabel.setIcon(null);
            inspectorIconLabel.setVisible(false);
            inspectorTitleLabel.setText(ruleNode.rule.getId());
            detailsPane.setText(BundleInspectorHtmlFormatter.formatRuleHtml(ruleNode.rule, darkTheme));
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
            detailsPane.setText(BundleInspectorHtmlFormatter.formatRootSummaryHtml(rootPathsModel.getSize(), darkTheme));
            sourcePreviewArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
            sourcePreviewArea.setText("");
        }
    }

    /** Updates theme-dependent icon tints, inspector HTML, and toolbar styling. */
    public void applyTheme(boolean darkTheme) {
        this.darkTheme = darkTheme;
        iconLoader.clearCache();
        EditorThemeSupport.applyTheme(sourcePreviewArea, darkTheme);
        diagnosticsPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, StudioThemeColors.resolveSeparatorColor()),
                BorderFactory.createEmptyBorder(3, 6, 3, 6)));
        updateInspectorFromSelection();
        bundleTree.repaint();
    }

    /** Returns a copy of the currently configured bundle root paths. */
    public List<Path> getRootPaths() {
        List<Path> paths = new ArrayList<>(rootPathsModel.getSize());
        for (int i = 0; i < rootPathsModel.getSize(); i++) {
            paths.add(rootPathsModel.getElementAt(i));
        }
        return Collections.unmodifiableList(paths);
    }

    /** Returns {@code true} if the test-mode toggle is currently enabled. */
    public boolean isTestModeEnabled() {
        return testModeCheckbox.isSelected();
    }

    /** Adds {@code bundlePath} to the root list (if absent) and triggers revalidation. */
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

    /** Returns the most recently computed workspace validation snapshot, or {@code null}. */
    public BundleWorkspaceSnapshot getLatestSnapshot() {
        return latestSnapshot;
    }

    /** Returns the directory of the currently selected bundle or rule node, or {@code null}. */
    public Path getSelectedBundleDirectory() {
        Object selected = bundleTree.getLastSelectedPathComponent();
        if (!(selected instanceof DefaultMutableTreeNode)) {
            return null;
        }
        Object userObject = ((DefaultMutableTreeNode) selected).getUserObject();
        if (userObject instanceof BundleTreeNodes.BundleTreeNode) {
            return ((BundleTreeNodes.BundleTreeNode) userObject).entry.getSourcePath();
        }
        if (userObject instanceof BundleTreeNodes.RuleTreeNode) {
            return ((BundleTreeNodes.RuleTreeNode) userObject).parentEntry.getSourcePath();
        }
        return null;
    }

    private RuleDefinition getSelectedRule() {
        Object selected = bundleTree.getLastSelectedPathComponent();
        if (!(selected instanceof DefaultMutableTreeNode)) {
            return null;
        }
        Object userObject = ((DefaultMutableTreeNode) selected).getUserObject();
        if (userObject instanceof BundleTreeNodes.RuleTreeNode) {
            return ((BundleTreeNodes.RuleTreeNode) userObject).rule;
        }
        return null;
    }

    private Path resolveSelectedEditableFile() {
        Object selected = bundleTree.getLastSelectedPathComponent();
        if (!(selected instanceof DefaultMutableTreeNode)) {
            return null;
        }
        Object userObject = ((DefaultMutableTreeNode) selected).getUserObject();
        if (userObject instanceof BundleTreeNodes.BundleTreeNode) {
            BundleEntry entry = ((BundleTreeNodes.BundleTreeNode) userObject).entry;
            if (entry.getManifestPath() != null) {
                return entry.getManifestPath();
            }
            if (entry.getSourcePath() != null) {
                return entry.getSourcePath().resolve("bundle.toml");
            }
            return null;
        }
        if (userObject instanceof BundleTreeNodes.RuleTreeNode) {
            BundleTreeNodes.RuleTreeNode ruleNode = (BundleTreeNodes.RuleTreeNode) userObject;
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

    /** Sets the listener notified when root paths or test-mode state change. */
    public void setStateChangeListener(Runnable stateChangeListener) {
        this.stateChangeListener = stateChangeListener;
    }

    /** Sets the listener notified after each bundle revalidation finishes. */
    public void setSnapshotListener(Consumer<BundleWorkspaceSnapshot> snapshotListener) {
        this.snapshotListener = snapshotListener;
    }

    /** Sets the listener invoked when the user opens a manifest or handler source file. */
    public void setOpenFileListener(Consumer<Path> openFileListener) {
        this.openFileListener = openFileListener;
    }

    /** Sets the listener invoked when the user selects a diagnostic entry to jump to source. */
    public void setOpenDiagnosticListener(Consumer<ValidationDiagnostic> openDiagnosticListener) {
        this.openDiagnosticListener = openDiagnosticListener;
    }

    /** Sets the listener invoked with {@code (bundleDir, qualifiedRuleId)} to open the Dry-Run Tester. */
    public void setTestRuleListener(BiConsumer<Path, String> testRuleListener) {
        this.testRuleListener = testRuleListener;
    }

    /** Sets the listener invoked when the user triggers New Bundle from the explorer. */
    public void setNewBundleListener(Runnable newBundleListener) {
        this.newBundleListener = newBundleListener;
    }

    /** Sets the listener invoked when the user triggers New Rule from the explorer. */
    public void setNewRuleListener(Runnable newRuleListener) {
        this.newRuleListener = newRuleListener;
    }

    private void notifyStateChanged() {
        if (stateChangeListener != null) {
            stateChangeListener.run();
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
