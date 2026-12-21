package io.byterules.studio.ui;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.studio.bundles.BundleEntry;
import io.byterules.studio.bundles.BundleExplorerService;
import io.byterules.studio.bundles.BundleWorkspaceSnapshot;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTree;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.event.TreeSelectionListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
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
    private final JButton addDirButton = new JButton("Add Directory...");
    private final JButton removeDirButton = new JButton("Remove Directory");
    private final JButton revalidateButton = new JButton("Revalidate");
    private final JButton newBundleButton = new JButton("New Bundle...");
    private final JButton newRuleButton = new JButton("New Rule...");
    private final JButton editInAuthoringButton = new JButton("Edit in Authoring");
    private final JButton testRuleButton = new JButton("Test Rule...");
    private final JCheckBox testModeCheckbox = new JCheckBox("Test Mode");

    private final DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode("Bundles");
    private final DefaultTreeModel treeModel = new DefaultTreeModel(rootNode);
    private final JTree bundleTree = new JTree(treeModel);

    private final JTextArea detailsArea = new JTextArea();
    private final JTextArea sourcePreviewArea = new JTextArea();
    private final JLabel validationStatusLabel = new JLabel("No bundles loaded");
    private final JTextArea diagnosticsArea = new JTextArea();

    private SwingWorker<BundleWorkspaceSnapshot, Void> activeWorker;
    private BundleWorkspaceSnapshot latestSnapshot;
    private Runnable stateChangeListener;
    private Consumer<BundleWorkspaceSnapshot> snapshotListener;
    private Consumer<Path> openFileListener;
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

        initLayout();
        wireEvents();
        refreshDirectoryControls();
        revalidateBundles();
    }

    private void initLayout() {
        JPanel controlBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        controlBar.add(new JLabel("Bundle Roots:"));
        rootPathsCombo.setPrototypeDisplayValue(new File("/path/to/byterules-bundles-directory").toPath());
        controlBar.add(rootPathsCombo);
        controlBar.add(addDirButton);
        controlBar.add(removeDirButton);
        controlBar.add(revalidateButton);
        controlBar.add(newBundleButton);
        controlBar.add(newRuleButton);
        controlBar.add(editInAuthoringButton);
        controlBar.add(testRuleButton);
        controlBar.add(testModeCheckbox);
        add(controlBar, BorderLayout.NORTH);

        bundleTree.setRootVisible(true);
        bundleTree.setShowsRootHandles(true);
        bundleTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        bundleTree.setCellRenderer(new BundleTreeCellRenderer());
        JScrollPane treeScroll = new JScrollPane(bundleTree);

        detailsArea.setEditable(false);
        detailsArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        detailsArea.setLineWrap(true);
        detailsArea.setWrapStyleWord(true);
        JScrollPane detailsScroll = new JScrollPane(detailsArea);
        detailsScroll.setBorder(BorderFactory.createTitledBorder("Metadata & Rule Details"));

        sourcePreviewArea.setEditable(false);
        sourcePreviewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane sourceScroll = new JScrollPane(sourcePreviewArea);
        sourceScroll.setBorder(BorderFactory.createTitledBorder("Source Preview"));

        JSplitPane inspectorSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, detailsScroll, sourceScroll);
        inspectorSplit.setResizeWeight(0.45);
        inspectorSplit.setContinuousLayout(true);

        JPanel validationPanel = new JPanel(new BorderLayout(4, 4));
        validationPanel.setBorder(BorderFactory.createTitledBorder("Validation Diagnostics"));
        validationStatusLabel.setFont(validationStatusLabel.getFont().deriveFont(Font.BOLD));
        validationStatusLabel.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        validationPanel.add(validationStatusLabel, BorderLayout.NORTH);

        diagnosticsArea.setEditable(false);
        diagnosticsArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        diagnosticsArea.setLineWrap(true);
        diagnosticsArea.setWrapStyleWord(true);
        validationPanel.add(new JScrollPane(diagnosticsArea), BorderLayout.CENTER);

        JSplitPane rightSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, inspectorSplit, validationPanel);
        rightSplit.setResizeWeight(0.72);
        rightSplit.setContinuousLayout(true);

        JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treeScroll, rightSplit);
        mainSplit.setResizeWeight(0.32);
        mainSplit.setContinuousLayout(true);
        add(mainSplit, BorderLayout.CENTER);
    }

    private void wireEvents() {
        addDirButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                addDirectoryViaChooser();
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

        revalidateButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                revalidateBundles();
            }
        });

        testModeCheckbox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                notifyStateChanged();
                revalidateBundles();
            }
        });

        newBundleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (newBundleListener != null) {
                    newBundleListener.run();
                }
            }
        });

        newRuleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (newRuleListener != null) {
                    newRuleListener.run();
                }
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
    }

    public void revalidateBundles() {
        if (activeWorker != null && !activeWorker.isDone()) {
            activeWorker.cancel(true);
        }

        final List<Path> roots = getRootPaths();
        final boolean testMode = isTestModeEnabled();
        validationStatusLabel.setText("Validating...");
        validationStatusLabel.setForeground(UIManager.getColor("Label.foreground"));
        revalidateButton.setEnabled(false);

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
                revalidateButton.setEnabled(true);
                try {
                    BundleWorkspaceSnapshot snapshot = get();
                    applySnapshot(snapshot);
                } catch (Exception ex) {
                    validationStatusLabel.setText("Validation Failed");
                    validationStatusLabel.setForeground(new Color(200, 60, 60));
                    diagnosticsArea.setText("Unexpected error during bundle validation: " + ex.getMessage());
                }
            }
        };
        activeWorker = worker;
        worker.execute();
    }

    private void applySnapshot(BundleWorkspaceSnapshot snapshot) {
        this.latestSnapshot = snapshot;
        rootNode.removeAllChildren();
        for (BundleEntry entry : snapshot.getEntries()) {
            DefaultMutableTreeNode bundleNode = new DefaultMutableTreeNode(new BundleTreeNode(entry));
            RuleBundle bundle = entry.getBundle();
            if (bundle != null && bundle.getRules() != null) {
                for (RuleDefinition rule : bundle.getRules()) {
                    bundleNode.add(new DefaultMutableTreeNode(new RuleTreeNode(entry, rule)));
                }
            }
            rootNode.add(bundleNode);
        }
        treeModel.reload();
        for (int i = 0; i < bundleTree.getRowCount(); i++) {
            bundleTree.expandRow(i);
        }

        if (snapshot.getRootPaths().isEmpty()) {
            validationStatusLabel.setText("No bundle directories configured — click Add Directory... to begin");
            validationStatusLabel.setForeground(UIManager.getColor("Label.foreground"));
            diagnosticsArea.setText("");
        } else if (snapshot.isOverallValid()) {
            validationStatusLabel.setText(
                    "PASS | Enabled Bundles: " + snapshot.getEnabledBundleCount()
                            + " | Compiled Rules: " + snapshot.getTotalCompiledRules()
                            + " | Test Mode: " + snapshot.isTestModeEnabled());
            validationStatusLabel.setForeground(new Color(46, 155, 86));
            diagnosticsArea.setText("All bundles validated and compiled cleanly.");
        } else {
            validationStatusLabel.setText(
                    "FAIL | Enabled Bundles: " + snapshot.getEnabledBundleCount()
                            + " | Compiled Rules: " + snapshot.getTotalCompiledRules()
                            + " | Test Mode: " + snapshot.isTestModeEnabled());
            validationStatusLabel.setForeground(new Color(210, 70, 70));
            StringBuilder diag = new StringBuilder();
            if (snapshot.getOverallErrorMessage() != null) {
                diag.append("Aggregate Error: ").append(snapshot.getOverallErrorMessage()).append("\n\n");
            }
            for (BundleEntry entry : snapshot.getEntries()) {
                if (!entry.isValid() && entry.getErrorMessage() != null) {
                    diag.append('[').append(entry.getDisplayName()).append("] ")
                            .append(entry.getErrorMessage()).append("\n\n");
                }
            }
            diagnosticsArea.setText(diag.toString().trim());
        }
        diagnosticsArea.setCaretPosition(0);
        updateInspectorFromSelection();
        updateSelectionActionButtons();
        if (snapshotListener != null) {
            snapshotListener.accept(snapshot);
        }
    }

    private void updateInspectorFromSelection() {
        Object selected = bundleTree.getLastSelectedPathComponent();
        if (!(selected instanceof DefaultMutableTreeNode)) {
            detailsArea.setText("Select a bundle or rule in the tree to inspect its metadata and source.");
            sourcePreviewArea.setText("");
            return;
        }

        Object userObject = ((DefaultMutableTreeNode) selected).getUserObject();
        if (userObject instanceof BundleTreeNode) {
            BundleEntry entry = ((BundleTreeNode) userObject).entry;
            detailsArea.setText(formatBundleDetails(entry));
            detailsArea.setCaretPosition(0);
            sourcePreviewArea.setText(entry.getManifestPreview());
            sourcePreviewArea.setCaretPosition(0);
        } else if (userObject instanceof RuleTreeNode) {
            RuleTreeNode ruleNode = (RuleTreeNode) userObject;
            detailsArea.setText(formatRuleDetails(ruleNode.rule));
            detailsArea.setCaretPosition(0);
            sourcePreviewArea.setText(BundleExplorerService.readSourcePreview(ruleNode.rule.getHandlerSource()));
            sourcePreviewArea.setCaretPosition(0);
        } else {
            detailsArea.setText("Configured Bundle Roots (" + rootPathsModel.getSize() + ")");
            sourcePreviewArea.setText("");
        }
    }

    private static String formatBundleDetails(BundleEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append("Source Path : ").append(entry.getSourcePath()).append('\n');
        sb.append("Manifest    : ").append(entry.getManifestPath()).append('\n');
        if (entry.isValid()) {
            sb.append("Validation  : PASS (compiledRules=").append(entry.getCompiledRuleCount()).append(")\n");
        } else {
            sb.append("Validation  : FAIL — ").append(entry.getErrorMessage()).append('\n');
        }

        RuleBundle bundle = entry.getBundle();
        if (bundle != null && bundle.getMetadata() != null) {
            BundleMetadata m = bundle.getMetadata();
            sb.append("\n[BundleMetadata]\n");
            sb.append("id           : ").append(m.getId()).append('\n');
            sb.append("name         : ").append(m.getName()).append('\n');
            sb.append("version      : ").append(m.getVersion()).append('\n');
            sb.append("enabled      : ").append(m.isEnabled()).append('\n');
            sb.append("description  : ").append(m.getDescription()).append('\n');
            sb.append("category     : ").append(m.getCategory()).append('\n');
            sb.append("tags         : ").append(m.getTags()).append('\n');
            sb.append("author       : ").append(m.getAuthor()).append('\n');
            sb.append("license      : ").append(m.getLicense()).append('\n');
            sb.append("defaultMode  : ").append(m.getDefaultMode()).append('\n');
            sb.append("defaultAction: ").append(m.getEffectiveDefaultAction()).append('\n');
            sb.append("jexlAllow    : ").append(m.getJexlAllow()).append('\n');
            sb.append("rulesCount   : ").append(bundle.getRules().size()).append('\n');
        }
        return sb.toString();
    }

    private static String formatRuleDetails(RuleDefinition rule) {
        StringBuilder sb = new StringBuilder();
        sb.append("[RuleDefinition]\n");
        sb.append("qualifiedId : ").append(rule.getQualifiedId()).append('\n');
        sb.append("enabled     : ").append(rule.isEnabled()).append('\n');
        sb.append("when        : ").append(rule.getWhen()).append('\n');
        sb.append("mode        : ").append(rule.getMode()).append('\n');
        sb.append("action      : ").append(rule.getAction()).append('\n');
        sb.append("message     : ").append(rule.getEffectiveMessage()).append('\n');

        TargetMatcherSpec t = rule.getTarget();
        if (t != null) {
            sb.append("\n[TargetMatcherSpec]\n");
            sb.append("classes     : ").append(t.getClasses()).append('\n');
            sb.append("supertype   : ").append(t.getSupertype()).append('\n');
            sb.append("classRegex  : ").append(t.getClassRegex()).append('\n');
            sb.append("methods     : ").append(t.getMethods()).append('\n');
            sb.append("params      : ").append(t.getParams()).append('\n');
        }

        HandlerSource hs = rule.getHandlerSource();
        if (hs != null) {
            sb.append("\n[HandlerSource]\n");
            sb.append("type        : ").append(hs.getType()).append('\n');
            sb.append("rawValue    : ").append(hs.getRawValue()).append('\n');
            sb.append("resolvedPath: ").append(hs.getResolvedPath()).append('\n');
        }
        return sb.toString();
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
                return "[ERROR] " + entry.getDisplayName();
            }
            BundleMetadata m = bundle.getMetadata();
            String statusTag;
            if (entry.isValid()) {
                statusTag = "OK";
            } else {
                statusTag = "ERROR";
            }
            String enabledTag;
            if (m.isEnabled()) {
                enabledTag = "enabled";
            } else {
                enabledTag = "disabled";
            }
            return m.getId()
                    + " v" + m.getVersion()
                    + " [" + enabledTag + ", " + bundle.getRules().size() + " rules, " + statusTag + "]";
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
            String enabledTag;
            if (rule.isEnabled()) {
                enabledTag = "";
            } else {
                enabledTag = " [disabled]";
            }
            return rule.getId()
                    + " (" + rule.getWhen()
                    + ", " + rule.getMode()
                    + ", " + rule.getAction()
                    + ", " + rule.getHandlerSource().getType()
                    + ")" + enabledTag;
        }
    }

    private static final class BundleTreeCellRenderer extends DefaultTreeCellRenderer {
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
            if (!(value instanceof DefaultMutableTreeNode) || sel) {
                return this;
            }
            Object userObject = ((DefaultMutableTreeNode) value).getUserObject();
            if (userObject instanceof BundleTreeNode) {
                BundleEntry entry = ((BundleTreeNode) userObject).entry;
                if (!entry.isValid()) {
                    setForeground(new Color(210, 70, 70));
                } else if (entry.getBundle() != null && !entry.getBundle().getMetadata().isEnabled()) {
                    setForeground(UIManager.getColor("Label.disabledForeground"));
                }
            } else if (userObject instanceof RuleTreeNode) {
                RuleTreeNode ruleNode = (RuleTreeNode) userObject;
                if (!ruleNode.parentEntry.isValid()) {
                    setForeground(new Color(210, 70, 70));
                } else if (!ruleNode.rule.isEnabled()) {
                    setForeground(UIManager.getColor("Label.disabledForeground"));
                }
            }
            return this;
        }
    }
}
