package io.byterules.studio.ui;

import io.byterules.studio.authoring.DiagnosticParser;
import io.byterules.studio.authoring.ValidationDiagnostic;
import io.byterules.studio.bundles.BundleExplorerService;
import io.byterules.studio.bundles.BundleTreeModelHelper;
import io.byterules.studio.bundles.BundleWorkspaceSnapshot;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Multi-tab RSyntaxTextArea Rule Authoring Workbench with inline Find Bar,
 * empty-state quick actions, toggleable Quick Reference panel, and click-to-jump Problems table.
 */
public final class RuleAuthoringPanel extends JPanel {

    private static final String CARD_EMPTY = "EMPTY";
    private static final String CARD_EDITOR = "EDITOR";
    private static final int DEFAULT_REFERENCE_WIDTH = 360;
    private static final int MIN_REFERENCE_WIDTH = 260;

    private final BundleExplorerService explorerService;
    private final Map<Path, EditorTab> openTabs = new LinkedHashMap<>();
    private final CardLayout editorCardLayout = new CardLayout();
    private final JPanel editorCardPanel = new JPanel(editorCardLayout);
    private final JTabbedPane editorTabs = new JTabbedPane(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);

    private final EditorFindBar findBar = new EditorFindBar(() -> {
        EditorTab active = getActiveTab();
        if (active == null) {
            return null;
        }
        return active.textArea;
    });

    private final DiagnosticsTableModel problemsModel = new DiagnosticsTableModel(true);
    private final JTable problemsTable = new JTable(problemsModel);
    private final JLabel problemsSummaryLabel = new JLabel("Problems (0)");

    private final JButton saveButton = new JButton("Save");
    private final JButton revertButton = new JButton("Revert");
    private final JButton testRuleButton = new JButton("Test Rule...");
    private final JToggleButton referenceToggleButton = new JToggleButton("Reference");
    private final QuickReferencePanel quickReferencePanel;
    private JSplitPane contentSplitPane;
    private int defaultContentDividerSize;
    private int savedReferenceWidth = DEFAULT_REFERENCE_WIDTH;

    private List<Path> workspaceRoots = Collections.emptyList();
    private boolean testModeEnabled = false;
    private boolean darkTheme = false;

    private Runnable openDirectoryCallback;
    private Runnable newBundleCallback;
    private Runnable newRuleCallback;
    private Runnable validationRequestedCallback;
    private Runnable testRuleCallback;

    /** Creates an authoring panel backed by a default {@link BundleExplorerService}. */
    public RuleAuthoringPanel() {
        this(new BundleExplorerService());
    }

    /**
     * Creates an authoring panel using the given {@link BundleExplorerService}.
     *
     * @param explorerService bundle validation service
     */
    public RuleAuthoringPanel(BundleExplorerService explorerService) {
        this.explorerService = explorerService;
        this.quickReferencePanel = new QuickReferencePanel(new Consumer<String>() {
            @Override
            public void accept(String snippet) {
                insertSnippetAtCaret(snippet);
            }
        });
        initLayout();
        wireEvents();
        updateEditorCard();
        updateToolbarButtons();
    }

    private void initLayout() {
        setLayout(new BorderLayout(4, 4));

        JPanel topArea = new JPanel(new BorderLayout());
        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);

        JButton findButton = new JButton("Find");
        findButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                findBar.showBar();
            }
        });

        toolbar.add(saveButton);
        toolbar.add(revertButton);
        toolbar.addSeparator();
        toolbar.add(findButton);
        toolbar.add(testRuleButton);
        toolbar.addSeparator();
        toolbar.add(referenceToggleButton);

        topArea.add(toolbar, BorderLayout.NORTH);

        topArea.add(findBar, BorderLayout.SOUTH);

        add(topArea, BorderLayout.NORTH);

        editorCardPanel.add(buildEmptyStatePanel(), CARD_EMPTY);
        editorCardPanel.add(editorTabs, CARD_EDITOR);

        JPanel problemsPanel = new JPanel(new BorderLayout(4, 4));
        problemsPanel.setBorder(BorderFactory.createEmptyBorder(4, 6, 6, 6));
        problemsSummaryLabel.setFont(problemsSummaryLabel.getFont().deriveFont(Font.BOLD));
        problemsPanel.add(problemsSummaryLabel, BorderLayout.NORTH);

        problemsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        problemsTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        problemsTable.getColumnModel().getColumn(0).setPreferredWidth(70);
        problemsTable.getColumnModel().getColumn(1).setPreferredWidth(240);
        problemsTable.getColumnModel().getColumn(2).setPreferredWidth(60);
        problemsTable.getColumnModel().getColumn(3).setPreferredWidth(60);
        problemsTable.getColumnModel().getColumn(4).setPreferredWidth(520);

        JScrollPane problemsScroll = new JScrollPane(problemsTable);
        problemsScroll.setPreferredSize(new Dimension(400, 150));
        problemsPanel.add(problemsScroll, BorderLayout.CENTER);

        JSplitPane editorProblemsSplitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, editorCardPanel, problemsPanel);
        editorProblemsSplitPane.setResizeWeight(0.76);
        editorProblemsSplitPane.setOneTouchExpandable(true);

        contentSplitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editorProblemsSplitPane, null);
        contentSplitPane.setResizeWeight(1.0);
        contentSplitPane.setContinuousLayout(true);
        contentSplitPane.setBorder(BorderFactory.createEmptyBorder());
        defaultContentDividerSize = contentSplitPane.getDividerSize();
        contentSplitPane.setDividerSize(0);
        add(contentSplitPane, BorderLayout.CENTER);

        quickReferencePanel.setVisible(false);
    }

    private JPanel buildEmptyStatePanel() {
        JPanel container = new JPanel(new GridBagLayout());
        JPanel content = new JPanel();
        content.setLayout(new javax.swing.BoxLayout(content, javax.swing.BoxLayout.Y_AXIS));

        JLabel title = new JLabel("No files open in Rule Authoring");
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 3.0f));
        title.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel subtitle = DialogFormHelper.createHintLabel(
                "Double-click a bundle or rule in Bundle Explorer, or use a quick action below.");
        subtitle.setAlignmentX(Component.CENTER_ALIGNMENT);

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 10));
        buttonRow.setOpaque(false);

        JButton openDirBtn = new JButton("Open Bundle Directory");
        openDirBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (openDirectoryCallback != null) {
                    openDirectoryCallback.run();
                }
            }
        });
        JButton newBundleBtn = new JButton("New Bundle...");
        newBundleBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (newBundleCallback != null) {
                    newBundleCallback.run();
                }
            }
        });
        JButton newRuleBtn = new JButton("New Rule...");
        newRuleBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (newRuleCallback != null) {
                    newRuleCallback.run();
                }
            }
        });

        buttonRow.add(openDirBtn);
        buttonRow.add(newBundleBtn);
        buttonRow.add(newRuleBtn);

        content.add(title);
        content.add(javax.swing.Box.createVerticalStrut(6));
        content.add(subtitle);
        content.add(javax.swing.Box.createVerticalStrut(8));
        content.add(buttonRow);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(12, 12, 12, 12);
        container.add(content, gbc);
        return container;
    }

    private void wireEvents() {
        saveButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                saveActiveTab();
            }
        });
        revertButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                revertActiveTab();
            }
        });
        testRuleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (testRuleCallback != null) {
                    testRuleCallback.run();
                }
            }
        });
        referenceToggleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                setReferenceVisible(referenceToggleButton.isSelected());
            }
        });

        editorTabs.addChangeListener(new ChangeListener() {
            @Override
            public void stateChanged(ChangeEvent e) {
                updateToolbarButtons();
            }
        });

        problemsTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = problemsTable.getSelectedRow();
                if (row >= 0) {
                    ValidationDiagnostic diagnostic = problemsModel.getAt(row);
                    if (diagnostic != null && diagnostic.getFilePath() != null) {
                        openFileAt(diagnostic.getFilePath(), diagnostic.getLine(), diagnostic.getColumn());
                    }
                }
            }
        });

        int menuMask = StudioPlatformSupport.getMenuShortcutKeyMaskEx();
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_S, menuMask), "saveActiveTab");
        getActionMap().put("saveActiveTab", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                saveActiveTab();
            }
        });

        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_F, menuMask), "showFindBar");
        getActionMap().put("showFindBar", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                findBar.showBar();
            }
        });
    }

    /** Shows or hides the docked {@link QuickReferencePanel} snippet drawer. */
    public void setReferenceVisible(boolean visible) {
        referenceToggleButton.setSelected(visible);
        if (visible) {
            quickReferencePanel.setVisible(true);
            contentSplitPane.setRightComponent(quickReferencePanel);
            contentSplitPane.setDividerSize(defaultContentDividerSize);
            if (contentSplitPane.getWidth() > 0) {
                int dividerLocation = contentSplitPane.getWidth() - savedReferenceWidth - defaultContentDividerSize;
                contentSplitPane.setDividerLocation(Math.max(200, dividerLocation));
            }
        } else {
            if (quickReferencePanel.isVisible() && quickReferencePanel.getWidth() >= MIN_REFERENCE_WIDTH) {
                savedReferenceWidth = quickReferencePanel.getWidth();
            }
            quickReferencePanel.setVisible(false);
            contentSplitPane.setRightComponent(null);
            contentSplitPane.setDividerSize(0);
        }
        contentSplitPane.revalidate();
        contentSplitPane.repaint();
        revalidate();
        repaint();
    }

    private void insertSnippetAtCaret(String snippet) {
        EditorTab active = getActiveTab();
        if (active == null || snippet == null || snippet.isEmpty()) {
            return;
        }
        active.textArea.replaceSelection(snippet);
        active.textArea.requestFocusInWindow();
    }

    private void updateEditorCard() {
        if (openTabs.isEmpty()) {
            editorCardLayout.show(editorCardPanel, CARD_EMPTY);
        } else {
            editorCardLayout.show(editorCardPanel, CARD_EDITOR);
        }
    }

    /** Updates the bundle roots and test-mode flag used when validating from the editor. */
    public void setWorkspaceState(List<Path> roots, boolean testModeEnabled) {
        if (roots == null) {
            this.workspaceRoots = Collections.emptyList();
        } else {
            this.workspaceRoots = new ArrayList<>(roots);
        }
        this.testModeEnabled = testModeEnabled;
    }

    /** Refreshes the inline diagnostics table from the latest workspace snapshot. */
    public void updateDiagnosticsFromSnapshot(BundleWorkspaceSnapshot snapshot) {
        List<ValidationDiagnostic> collected = BundleTreeModelHelper.collectDiagnostics(snapshot);
        problemsModel.setDiagnostics(collected);
        problemsSummaryLabel.setText("Problems (" + collected.size() + ")");
    }

    /** Opens {@code filePath} in an editor tab, activating the existing tab if already open. */
    public void openFile(Path filePath) {
        if (filePath == null) {
            return;
        }
        Path normalized = filePath.toAbsolutePath().normalize();
        EditorTab existing = openTabs.get(normalized);
        if (existing != null) {
            editorTabs.setSelectedComponent(existing.scrollPane);
            updateEditorCard();
            existing.textArea.requestFocusInWindow();
            return;
        }
        if (!Files.isRegularFile(normalized)) {
            JOptionPane.showMessageDialog(
                    this,
                    "File does not exist: " + normalized,
                    "Open File Error",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        String content;
        try {
            content = new String(Files.readAllBytes(normalized), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Failed to read file " + normalized + ": " + ex.getMessage(),
                    "Open File Error",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        RSyntaxTextArea textArea = createTextArea(normalized, content);
        RTextScrollPane scrollPane = new RTextScrollPane(textArea);
        scrollPane.setLineNumbersEnabled(true);
        scrollPane.setFoldIndicatorEnabled(SyntaxConstants.SYNTAX_STYLE_JAVA.equals(textArea.getSyntaxEditingStyle()));

        EditorTab tab = new EditorTab(normalized, textArea, scrollPane);
        openTabs.put(normalized, tab);
        editorTabs.addTab(tab.baseTitle(), scrollPane);
        int tabIndex = editorTabs.indexOfComponent(scrollPane);
        editorTabs.setTabComponentAt(tabIndex, createTabHeader(tab));
        editorTabs.setSelectedComponent(scrollPane);
        updateEditorCard();
        textArea.requestFocusInWindow();
        updateToolbarButtons();
    }

    /** Opens {@code filePath} and moves the caret to the given 1-based line and column. */
    public void openFileAt(Path filePath, int line, int column) {
        openFile(filePath);
        if (filePath == null) {
            return;
        }
        EditorTab tab = openTabs.get(filePath.toAbsolutePath().normalize());
        if (tab == null) {
            return;
        }
        int targetLine = Math.max(0, line - 1);
        int lineCount = tab.textArea.getLineCount();
        if (targetLine >= lineCount) {
            targetLine = Math.max(0, lineCount - 1);
        }
        try {
            int lineStart = tab.textArea.getLineStartOffset(targetLine);
            int lineEnd = tab.textArea.getLineEndOffset(targetLine);
            int colOffset = Math.max(0, column - 1);
            int targetOffset = Math.min(lineStart + colOffset, Math.max(lineStart, lineEnd - 1));
            tab.textArea.setCaretPosition(targetOffset);
            tab.textArea.requestFocusInWindow();
        } catch (BadLocationException ignored) {
            // Keep existing caret position if document offset calculation fails.
        }
    }

    private RSyntaxTextArea createTextArea(Path filePath, String content) {
        final RSyntaxTextArea textArea = new RSyntaxTextArea(24, 90);
        String style = EditorThemeSupport.syntaxStyleForPath(filePath);
        textArea.setSyntaxEditingStyle(style);
        textArea.setCodeFoldingEnabled(SyntaxConstants.SYNTAX_STYLE_JAVA.equals(style));
        textArea.setBracketMatchingEnabled(true);
        textArea.setAutoIndentEnabled(true);
        textArea.setTabSize(4);
        textArea.setTabsEmulated(true);
        textArea.setText(content);
        textArea.setCaretPosition(0);
        textArea.discardAllEdits();
        EditorThemeSupport.applyTheme(textArea, darkTheme);

        int menuMask = StudioPlatformSupport.getMenuShortcutKeyMaskEx();
        textArea.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_S, menuMask), "saveTabShortcut");
        textArea.getActionMap().put("saveTabShortcut", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                saveActiveTab();
            }
        });
        textArea.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_F, menuMask), "findTabShortcut");
        textArea.getActionMap().put("findTabShortcut", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                findBar.showBar();
            }
        });

        textArea.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                markDirty(textArea);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                markDirty(textArea);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                markDirty(textArea);
            }
        });

        return textArea;
    }

    private void markDirty(RSyntaxTextArea textArea) {
        for (EditorTab tab : openTabs.values()) {
            if (tab.textArea == textArea && !tab.dirty) {
                tab.dirty = true;
                refreshTabTitle(tab);
                updateToolbarButtons();
                return;
            }
        }
    }

    private JPanel createTabHeader(final EditorTab tab) {
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        header.setOpaque(false);
        tab.titleLabel.setText(tab.baseTitle());
        header.add(tab.titleLabel);

        JButton closeBtn = new JButton("x");
        closeBtn.setMargin(new Insets(0, 4, 0, 4));
        closeBtn.setBorderPainted(false);
        closeBtn.setContentAreaFilled(false);
        closeBtn.setFocusable(false);
        closeBtn.setToolTipText("Close tab");
        closeBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                closeTab(tab);
            }
        });
        header.add(closeBtn);
        return header;
    }

    private void refreshTabTitle(EditorTab tab) {
        if (tab.dirty) {
            tab.titleLabel.setText("*" + tab.baseTitle());
        } else {
            tab.titleLabel.setText(tab.baseTitle());
        }
    }

    private boolean closeTab(EditorTab tab) {
        if (tab.dirty) {
            int choice = JOptionPane.showConfirmDialog(
                    this,
                    "Save changes to " + tab.baseTitle() + " before closing?",
                    "Unsaved Changes",
                    JOptionPane.YES_NO_CANCEL_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (choice == JOptionPane.CANCEL_OPTION || choice == JOptionPane.CLOSED_OPTION) {
                return false;
            }
            if (choice == JOptionPane.YES_OPTION && !saveTab(tab)) {
                return false;
            }
        }
        editorTabs.remove(tab.scrollPane);
        openTabs.remove(tab.filePath);
        updateEditorCard();
        updateToolbarButtons();
        return true;
    }

    /** Saves the currently selected editor tab. Returns {@code true} if saved or no tab is active. */
    public boolean saveActiveTab() {
        EditorTab active = getActiveTab();
        if (active == null) {
            return true;
        }
        boolean saved = saveTab(active);
        if (saved) {
            triggerValidation();
        }
        return saved;
    }

    /** Saves all dirty editor tabs. Returns {@code true} if every save succeeded. */
    public boolean saveAllTabs() {
        boolean allSaved = true;
        boolean anySaved = false;
        for (EditorTab tab : new ArrayList<>(openTabs.values())) {
            if (tab.dirty) {
                if (saveTab(tab)) {
                    anySaved = true;
                } else {
                    allSaved = false;
                }
            }
        }
        if (anySaved) {
            triggerValidation();
        }
        return allSaved;
    }

    private boolean saveTab(EditorTab tab) {
        try {
            Files.write(tab.filePath, tab.textArea.getText().getBytes(StandardCharsets.UTF_8));
            tab.dirty = false;
            refreshTabTitle(tab);
            updateToolbarButtons();
            return true;
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Failed to save " + tab.filePath + ": " + ex.getMessage(),
                    "Save Error",
                    JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private void revertActiveTab() {
        EditorTab active = getActiveTab();
        if (active == null) {
            return;
        }
        if (active.dirty) {
            int choice = JOptionPane.showConfirmDialog(
                    this,
                    "Discard unsaved changes in " + active.baseTitle() + "?",
                    "Revert File",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (choice != JOptionPane.YES_OPTION) {
                return;
            }
        }
        try {
            reloadTabContent(active, active.filePath);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Failed to revert " + active.filePath + ": " + ex.getMessage(),
                    "Revert Error",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void triggerValidation() {
        if (validationRequestedCallback != null) {
            validationRequestedCallback.run();
            return;
        }
        final List<Path> rootsSnapshot = new ArrayList<>(workspaceRoots);
        final boolean testModeSnapshot = testModeEnabled;
        new SwingWorker<BundleWorkspaceSnapshot, Void>() {
            @Override
            protected BundleWorkspaceSnapshot doInBackground() {
                return explorerService.loadAndValidate(rootsSnapshot, testModeSnapshot);
            }

            @Override
            protected void done() {
                try {
                    updateDiagnosticsFromSnapshot(get());
                } catch (Exception ex) {
                    problemsModel.setDiagnostics(DiagnosticParser.parseThrowable(ex, null));
                    problemsSummaryLabel.setText("Problems (" + problemsModel.getRowCount() + ")");
                }
            }
        }.execute();
    }

    /** Applies the light or dark RSyntaxTextArea theme to all open tabs and the reference panel. */
    public void applyTheme(boolean darkTheme) {
        this.darkTheme = darkTheme;
        for (EditorTab tab : openTabs.values()) {
            EditorThemeSupport.applyTheme(tab.textArea, darkTheme);
        }
        quickReferencePanel.applyTheme(darkTheme);
    }

    /** Returns {@code true} if {@code filePath} is open in a tab with unsaved changes. */
    public boolean isFileDirty(Path filePath) {
        if (filePath == null) {
            return false;
        }
        EditorTab tab = openTabs.get(filePath.toAbsolutePath().normalize());
        return tab != null && tab.dirty;
    }

    /** Saves the tab for {@code filePath} if open. Returns {@code true} if saved or not open. */
    public boolean saveFile(Path filePath) {
        if (filePath == null) {
            return true;
        }
        EditorTab tab = openTabs.get(filePath.toAbsolutePath().normalize());
        if (tab == null || !tab.dirty) {
            return true;
        }
        return saveTab(tab);
    }

    /** Reloads {@code filePath} from disk if it is open in a tab with no unsaved edits. */
    public void reloadIfOpenAndClean(Path filePath) {
        if (filePath == null) {
            return;
        }
        Path normalized = filePath.toAbsolutePath().normalize();
        EditorTab tab = openTabs.get(normalized);
        if (tab == null || tab.dirty || !Files.isRegularFile(normalized)) {
            return;
        }
        try {
            reloadTabContent(tab, normalized);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Failed to reload " + normalized + ": " + ex.getMessage(),
                    "Reload Error",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private boolean hasUnsavedChanges() {
        for (EditorTab tab : openTabs.values()) {
            if (tab.dirty) {
                return true;
            }
        }
        return false;
    }

    /**
     * Prompts the user to save, discard, or cancel when dirty tabs exist before closing.
     *
     * @param parent parent component for the confirmation dialog
     * @return {@code true} if it is safe to proceed with closing
     */
    public boolean confirmCloseAllDirtyTabs(Component parent) {
        if (!hasUnsavedChanges()) {
            return true;
        }
        int choice = JOptionPane.showConfirmDialog(
                parent,
                "You have unsaved changes in the Rule Authoring editor. Save all before exiting?",
                "Unsaved Changes",
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE);
        if (choice == JOptionPane.CANCEL_OPTION || choice == JOptionPane.CLOSED_OPTION) {
            return false;
        }
        if (choice == JOptionPane.YES_OPTION) {
            return saveAllTabs();
        }
        return true;
    }

    private void reloadTabContent(EditorTab tab, Path sourcePath) throws IOException {
        String content = new String(Files.readAllBytes(sourcePath), StandardCharsets.UTF_8);
        tab.textArea.setText(content);
        tab.textArea.setCaretPosition(0);
        tab.textArea.discardAllEdits();
        tab.dirty = false;
        refreshTabTitle(tab);
        updateToolbarButtons();
    }

    private EditorTab getActiveTab() {
        Component selected = editorTabs.getSelectedComponent();
        if (selected == null) {
            return null;
        }
        for (EditorTab tab : openTabs.values()) {
            if (tab.scrollPane == selected) {
                return tab;
            }
        }
        return null;
    }

    private void updateToolbarButtons() {
        EditorTab active = getActiveTab();
        boolean hasActive = active != null;
        saveButton.setEnabled(hasActive && active.dirty);
        revertButton.setEnabled(hasActive);
    }

    /** Sets the callback invoked when the user clicks Open Directory. */
    public void setOpenDirectoryCallback(Runnable openDirectoryCallback) {
        this.openDirectoryCallback = openDirectoryCallback;
    }

    /** Sets the callback invoked when the user clicks New Bundle. */
    public void setNewBundleCallback(Runnable newBundleCallback) {
        this.newBundleCallback = newBundleCallback;
    }

    /** Sets the callback invoked when the user clicks New Rule. */
    public void setNewRuleCallback(Runnable newRuleCallback) {
        this.newRuleCallback = newRuleCallback;
    }

    /** Sets the callback invoked when validation is requested from the editor toolbar. */
    public void setValidationRequestedCallback(Runnable validationRequestedCallback) {
        this.validationRequestedCallback = validationRequestedCallback;
    }

    /** Sets the callback invoked when the user requests to dry-run the current rule. */
    public void setTestRuleCallback(Runnable testRuleCallback) {
        this.testRuleCallback = testRuleCallback;
    }

    private static final class EditorTab {
        private final Path filePath;
        private final RSyntaxTextArea textArea;
        private final RTextScrollPane scrollPane;
        private final JLabel titleLabel = new JLabel("", SwingConstants.LEFT);
        private boolean dirty = false;

        private EditorTab(Path filePath, RSyntaxTextArea textArea, RTextScrollPane scrollPane) {
            this.filePath = filePath;
            this.textArea = textArea;
            this.scrollPane = scrollPane;
        }

        private String baseTitle() {
            if (filePath.getFileName() == null) {
                return filePath.toString();
            }
            return filePath.getFileName().toString();
        }
    }

}
