package io.byterules.studio.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatLaf;
import io.byterules.studio.StudioPreferences;
import io.byterules.studio.authoring.BundleScaffolder;
import io.byterules.studio.authoring.ScaffoldResult;
import io.byterules.studio.authoring.ValidationDiagnostic;
import io.byterules.studio.bundles.BundleEntry;
import io.byterules.studio.bundles.BundleTreeModelHelper;
import io.byterules.studio.bundles.BundleWorkspaceSnapshot;
import io.byterules.studio.bundles.ReloadTriggerHelper;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Main Swing + FlatLaf frame for ByteRules Studio.
 */
public final class StudioMainFrame extends JFrame {

    private static final Color STATUS_PASS_COLOR = new Color(46, 155, 86);
    private static final Color STATUS_ERROR_COLOR = new Color(210, 70, 70);

    private final StudioPreferences preferences;
    private final BundleScaffolder scaffolder = new BundleScaffolder();
    private final BundleExplorerPanel bundleExplorerPanel;
    private final RuleAuthoringPanel ruleAuthoringPanel;
    private final DryRunTesterPanel dryRunTesterPanel;
    private final LiveAuditViewerPanel liveAuditViewerPanel;
    private final JTabbedPane tabbedPane = new JTabbedPane();
    private final JPanel actionBar = new JPanel(new BorderLayout(12, 0));
    private final JButton newBundleButton = new JButton("New Bundle...");
    private final JButton newRuleButton = new JButton("New Rule...");
    private final JButton openBundleButton = new JButton("Open Directory...");
    private final JButton saveAllButton = new JButton("Save All");
    private final JButton revalidateButton = new JButton("Revalidate");
    private final JButton triggerReloadButton = new JButton("Trigger Reload");
    private final JPanel statusBar = new JPanel(new BorderLayout(12, 0));
    private final JLabel bundleStatusLabel = new JLabel("No bundles loaded");
    private final JLabel udpStatusLabel = new JLabel();
    private final JButton themeToggleButton = new JButton();

    private boolean darkTheme;

    public StudioMainFrame(
            StudioPreferences preferences,
            List<Path> initialBundlePaths,
            int initialUdpPort,
            boolean initialTestMode,
            boolean initialDarkTheme) {
        super("ByteRules Studio");
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
        this.darkTheme = initialDarkTheme;

        setIconImages(StudioAppIcon.loadWindowIcons());
        setPreferredSize(new Dimension(1320, 840));
        setMinimumSize(new Dimension(980, 620));
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);

        this.bundleExplorerPanel = new BundleExplorerPanel(initialBundlePaths, initialTestMode);
        this.bundleExplorerPanel.applyTheme(darkTheme);
        this.ruleAuthoringPanel = new RuleAuthoringPanel();
        this.ruleAuthoringPanel.setWorkspaceState(
                bundleExplorerPanel.getRootPaths(),
                bundleExplorerPanel.isTestModeEnabled());
        this.ruleAuthoringPanel.applyTheme(darkTheme);
        this.dryRunTesterPanel = new DryRunTesterPanel();
        this.liveAuditViewerPanel = new LiveAuditViewerPanel(initialUdpPort);

        initMenuBar();
        initToolBar();
        initTabs();
        initStatusBar();
        wireCallbacks();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown();
            }
        });

        refreshActionBarAppearance();
        refreshAllIcons();
        updateUdpStatusLabel();
        pack();
        setLocationRelativeTo(null);
        liveAuditViewerPanel.startListeningIfConfigured();
    }

    private void initMenuBar() {
        JMenuBar menuBar = new JMenuBar();

        int menuMask = StudioPlatformSupport.getMenuShortcutKeyMaskEx();
        int menuShiftMask = menuMask | InputEvent.SHIFT_DOWN_MASK;

        JMenu fileMenu = new JMenu("File");
        JMenuItem newBundleItem = new JMenuItem("New Bundle...");
        newBundleItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, menuShiftMask));
        newBundleItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openNewBundleWizard();
            }
        });
        JMenuItem newRuleItem = new JMenuItem("New Rule...");
        newRuleItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, menuMask));
        newRuleItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openNewRuleWizard();
            }
        });
        JMenuItem openDirItem = new JMenuItem("Open Bundle Directory...");
        openDirItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, menuMask));
        openDirItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                bundleExplorerPanel.addDirectoryViaChooser();
            }
        });
        JMenuItem saveItem = new JMenuItem("Save");
        saveItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, menuMask));
        saveItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                ruleAuthoringPanel.saveActiveTab();
            }
        });
        JMenuItem saveAllItem = new JMenuItem("Save All");
        saveAllItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, menuShiftMask));
        saveAllItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                ruleAuthoringPanel.saveAllTabs();
            }
        });
        JMenuItem revalidateItem = new JMenuItem("Refresh / Revalidate Bundles");
        revalidateItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_R, menuMask));
        revalidateItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                bundleExplorerPanel.revalidateBundles();
            }
        });
        JMenuItem triggerReloadItem = new JMenuItem("Trigger Reload");
        triggerReloadItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_R, menuShiftMask));
        triggerReloadItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                triggerAgentReload();
            }
        });
        fileMenu.add(newBundleItem);
        fileMenu.add(newRuleItem);
        fileMenu.addSeparator();
        fileMenu.add(openDirItem);
        fileMenu.add(saveItem);
        fileMenu.add(saveAllItem);
        fileMenu.add(revalidateItem);
        fileMenu.add(triggerReloadItem);
        if (!StudioPlatformSupport.isMacOS()) {
            JMenuItem exitItem = new JMenuItem("Exit");
            exitItem.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    shutdown();
                }
            });
            fileMenu.addSeparator();
            fileMenu.add(exitItem);
        }

        JMenu viewMenu = new JMenu("View");
        JMenuItem toggleThemeItem = new JMenuItem("Toggle Light/Dark Theme");
        toggleThemeItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_T, menuShiftMask));
        toggleThemeItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggleTheme();
            }
        });
        viewMenu.add(toggleThemeItem);

        JMenu auditMenu = new JMenu("Audit");
        JMenuItem toggleListenItem = new JMenuItem("Start/Stop UDP Listener");
        toggleListenItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                liveAuditViewerPanel.toggleListening();
            }
        });
        JMenuItem clearEventsItem = new JMenuItem("Clear Events");
        clearEventsItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                liveAuditViewerPanel.clearEvents();
            }
        });
        JMenuItem exportCsvItem = new JMenuItem("Export CSV...");
        exportCsvItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                liveAuditViewerPanel.exportViaDialog("csv");
            }
        });
        JMenuItem exportJsonlItem = new JMenuItem("Export JSONL...");
        exportJsonlItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                liveAuditViewerPanel.exportViaDialog("jsonl");
            }
        });
        auditMenu.add(toggleListenItem);
        auditMenu.add(clearEventsItem);
        auditMenu.addSeparator();
        auditMenu.add(exportCsvItem);
        auditMenu.add(exportJsonlItem);

        JMenu helpMenu = new JMenu("Help");
        JMenuItem quickRefItem = new JMenuItem("ByteRules Quick Reference");
        quickRefItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                tabbedPane.setSelectedComponent(ruleAuthoringPanel);
                ruleAuthoringPanel.setReferenceVisible(true);
            }
        });
        helpMenu.add(quickRefItem);
        if (!StudioPlatformSupport.isMacOS()) {
            JMenuItem aboutItem = new JMenuItem("About ByteRules Studio");
            aboutItem.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    showAboutDialog();
                }
            });
            helpMenu.addSeparator();
            helpMenu.add(aboutItem);
        }

        menuBar.add(fileMenu);
        menuBar.add(viewMenu);
        menuBar.add(auditMenu);
        menuBar.add(helpMenu);
        setJMenuBar(menuBar);
    }

    private void initToolBar() {
        configureActionButton(newBundleButton, "Create a new rule bundle scaffold");
        newBundleButton.putClientProperty(FlatClientProperties.STYLE,
                "background: $Button.default.background;"
                        + " foreground: $Button.default.foreground;"
                        + " borderColor: $Button.default.borderColor;"
                        + " hoverBackground: $Button.default.hoverBackground;"
                        + " hoverBorderColor: $Button.default.hoverBorderColor;"
                        + " focusedBorderColor: $Button.default.focusedBorderColor;"
                        + " pressedBackground: $Button.default.pressedBackground;"
                        + " font: bold");
        newBundleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openNewBundleWizard();
            }
        });

        configureActionButton(newRuleButton, "Add a new rule to an existing bundle");
        newRuleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openNewRuleWizard();
            }
        });

        configureActionButton(openBundleButton, "Open a directory containing rule bundles");
        openBundleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                bundleExplorerPanel.addDirectoryViaChooser();
            }
        });

        configureActionButton(saveAllButton, "Save all modified authoring tabs");
        saveAllButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                ruleAuthoringPanel.saveAllTabs();
            }
        });

        configureActionButton(revalidateButton, "Reload and revalidate all configured bundles");
        revalidateButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                bundleExplorerPanel.revalidateBundles();
            }
        });

        configureActionButton(
                triggerReloadButton,
                "Touch .reload in configured bundle roots to signal running agents to reload");
        triggerReloadButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                triggerAgentReload();
            }
        });

        configureActionButton(themeToggleButton, "Switch between Light and Dark theme");
        themeToggleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggleTheme();
            }
        });

        JPanel leftActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        leftActions.setOpaque(false);
        leftActions.add(newBundleButton);
        leftActions.add(newRuleButton);

        JSeparator groupSeparator = new JSeparator(SwingConstants.VERTICAL);
        groupSeparator.setPreferredSize(new Dimension(2, 22));
        leftActions.add(groupSeparator);

        leftActions.add(openBundleButton);
        leftActions.add(saveAllButton);
        leftActions.add(revalidateButton);
        leftActions.add(triggerReloadButton);

        JPanel rightActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        rightActions.setOpaque(false);
        rightActions.add(themeToggleButton);

        actionBar.setOpaque(true);
        actionBar.add(leftActions, BorderLayout.WEST);
        actionBar.add(rightActions, BorderLayout.EAST);

        refreshActionBarAppearance();
        add(actionBar, BorderLayout.NORTH);
    }

    private static void configureActionButton(JButton button, String tooltip) {
        button.setFocusable(false);
        button.setIconTextGap(6);
        button.setToolTipText(tooltip);
    }

    private void refreshActionBarAppearance() {
        Color border = UIManager.getColor("Separator.foreground");
        if (border == null) {
            border = new Color(180, 180, 180);
        }
        Color barBackground;
        if (darkTheme) {
            barBackground = new Color(0x2B, 0x2D, 0x31);
        } else {
            barBackground = new Color(0xF6, 0xF8, 0xFA);
        }
        actionBar.setBackground(barBackground);
        actionBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 1, 0, border),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));
    }

    private void initTabs() {
        tabbedPane.addTab("Bundle Explorer", bundleExplorerPanel);
        tabbedPane.addTab("Rule Authoring", ruleAuthoringPanel);
        tabbedPane.addTab("Dry-Run Tester", dryRunTesterPanel);
        tabbedPane.addTab("Live Audit Viewer", liveAuditViewerPanel);
        add(tabbedPane, BorderLayout.CENTER);
    }

    private void initStatusBar() {
        refreshStatusBarBorder();
        bundleStatusLabel.setForeground(DialogFormHelper.resolveMutedForeground());
        statusBar.add(bundleStatusLabel, BorderLayout.WEST);
        statusBar.add(udpStatusLabel, BorderLayout.EAST);
        add(statusBar, BorderLayout.SOUTH);
    }

    private void refreshStatusBarBorder() {
        Color border = UIManager.getColor("Separator.foreground");
        if (border == null) {
            border = new Color(180, 180, 180);
        }
        statusBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, border),
                BorderFactory.createEmptyBorder(3, 10, 3, 10)));
    }

    private void wireCallbacks() {
        liveAuditViewerPanel.setStatusListener(new Runnable() {
            @Override
            public void run() {
                updateUdpStatusLabel();
            }
        });
        bundleExplorerPanel.setStateChangeListener(new Runnable() {
            @Override
            public void run() {
                List<Path> roots = bundleExplorerPanel.getRootPaths();
                boolean testMode = bundleExplorerPanel.isTestModeEnabled();
                preferences.setBundlePaths(roots);
                preferences.setTestModeEnabled(testMode);
                ruleAuthoringPanel.setWorkspaceState(roots, testMode);
            }
        });
        bundleExplorerPanel.setSnapshotListener(new Consumer<BundleWorkspaceSnapshot>() {
            @Override
            public void accept(BundleWorkspaceSnapshot snapshot) {
                ruleAuthoringPanel.updateDiagnosticsFromSnapshot(snapshot);
                dryRunTesterPanel.updateWorkspaceSnapshot(snapshot);
                updateBundleStatusLabel(snapshot);
            }
        });
        bundleExplorerPanel.setOpenFileListener(new Consumer<Path>() {
            @Override
            public void accept(Path file) {
                ruleAuthoringPanel.openFile(file);
                tabbedPane.setSelectedComponent(ruleAuthoringPanel);
            }
        });
        bundleExplorerPanel.setOpenDiagnosticListener(new Consumer<ValidationDiagnostic>() {
            @Override
            public void accept(ValidationDiagnostic diagnostic) {
                if (diagnostic != null && diagnostic.getFilePath() != null) {
                    ruleAuthoringPanel.openFileAt(
                            diagnostic.getFilePath(),
                            diagnostic.getLine(),
                            diagnostic.getColumn());
                    tabbedPane.setSelectedComponent(ruleAuthoringPanel);
                }
            }
        });
        bundleExplorerPanel.setTestRuleListener(new BiConsumer<Path, String>() {
            @Override
            public void accept(Path bundleDir, String qualifiedRuleId) {
                dryRunTesterPanel.selectRule(bundleDir, qualifiedRuleId);
                tabbedPane.setSelectedComponent(dryRunTesterPanel);
            }
        });
        bundleExplorerPanel.setNewBundleListener(new Runnable() {
            @Override
            public void run() {
                openNewBundleWizard();
            }
        });
        bundleExplorerPanel.setNewRuleListener(new Runnable() {
            @Override
            public void run() {
                openNewRuleWizard();
            }
        });

        ruleAuthoringPanel.setOpenDirectoryCallback(new Runnable() {
            @Override
            public void run() {
                bundleExplorerPanel.addDirectoryViaChooser();
            }
        });
        ruleAuthoringPanel.setNewBundleCallback(new Runnable() {
            @Override
            public void run() {
                openNewBundleWizard();
            }
        });
        ruleAuthoringPanel.setNewRuleCallback(new Runnable() {
            @Override
            public void run() {
                openNewRuleWizard();
            }
        });
        ruleAuthoringPanel.setValidationRequestedCallback(new Runnable() {
            @Override
            public void run() {
                bundleExplorerPanel.revalidateBundles();
            }
        });
        ruleAuthoringPanel.setTestRuleCallback(new Runnable() {
            @Override
            public void run() {
                tabbedPane.setSelectedComponent(dryRunTesterPanel);
            }
        });
    }

    private void updateBundleStatusLabel(BundleWorkspaceSnapshot snapshot) {
        bundleStatusLabel.setText(BundleTreeModelHelper.formatWorkspaceStatusSummary(snapshot));
        if (snapshot == null || snapshot.getRootPaths().isEmpty()) {
            bundleStatusLabel.setForeground(DialogFormHelper.resolveMutedForeground());
        } else if (snapshot.isOverallValid()) {
            bundleStatusLabel.setForeground(STATUS_PASS_COLOR);
        } else {
            bundleStatusLabel.setForeground(STATUS_ERROR_COLOR);
        }
    }

    private void openNewBundleWizard() {
        Path initialParent = null;
        List<Path> roots = bundleExplorerPanel.getRootPaths();
        if (!roots.isEmpty()) {
            Path first = roots.get(0);
            if (first.getParent() != null) {
                initialParent = first.getParent();
            } else {
                initialParent = first;
            }
        }
        ScaffoldResult result = NewBundleDialog.showDialog(this, initialParent, scaffolder, darkTheme);
        if (result == null) {
            return;
        }
        bundleExplorerPanel.addBundleRootAndRevalidate(result.getBundleDirectory());
        ruleAuthoringPanel.openFile(result.getManifestFile());
        tabbedPane.setSelectedComponent(ruleAuthoringPanel);
    }

    private void openNewRuleWizard() {
        List<Path> bundleDirs = collectLoadedBundleDirectories();
        if (bundleDirs.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Load or create a bundle first before adding a rule.",
                    "No Loaded Bundles",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<Path> dirtyManifests = new ArrayList<>();
        for (Path bundleDir : bundleDirs) {
            Path manifest = bundleDir.resolve("bundle.toml");
            if (ruleAuthoringPanel.isFileDirty(manifest)) {
                dirtyManifests.add(manifest);
            }
        }
        if (!dirtyManifests.isEmpty()) {
            int choice = JOptionPane.showConfirmDialog(
                    this,
                    "One or more open bundle.toml files have unsaved changes. "
                            + "Save them before running the New Rule wizard?",
                    "Unsaved bundle.toml Changes",
                    JOptionPane.YES_NO_CANCEL_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (choice == JOptionPane.CANCEL_OPTION || choice == JOptionPane.CLOSED_OPTION) {
                return;
            }
            if (choice == JOptionPane.YES_OPTION) {
                for (Path dirtyManifest : dirtyManifests) {
                    if (!ruleAuthoringPanel.saveFile(dirtyManifest)) {
                        return;
                    }
                }
            }
        }
        Path preselected = bundleExplorerPanel.getSelectedBundleDirectory();
        ScaffoldResult result = NewRuleDialog.showDialog(this, bundleDirs, preselected, scaffolder);
        if (result == null) {
            return;
        }
        bundleExplorerPanel.revalidateBundles();
        ruleAuthoringPanel.reloadIfOpenAndClean(result.getManifestFile());
        ruleAuthoringPanel.openFile(result.getManifestFile());
        if (result.getCreatedHandlerOrScriptFile() != null) {
            ruleAuthoringPanel.openFile(result.getCreatedHandlerOrScriptFile());
        }
        tabbedPane.setSelectedComponent(ruleAuthoringPanel);
    }

    private List<Path> collectLoadedBundleDirectories() {
        List<Path> dirs = new ArrayList<>();
        BundleWorkspaceSnapshot snapshot = bundleExplorerPanel.getLatestSnapshot();
        if (snapshot != null) {
            for (BundleEntry entry : snapshot.getEntries()) {
                if (entry.getSourcePath() != null && !dirs.contains(entry.getSourcePath())) {
                    dirs.add(entry.getSourcePath());
                }
            }
        }
        return dirs;
    }

    private void toggleTheme() {
        darkTheme = !darkTheme;
        StudioPlatformSupport.setupLookAndFeel(darkTheme);
        FlatLaf.updateUI();
        bundleExplorerPanel.applyTheme(darkTheme);
        ruleAuthoringPanel.applyTheme(darkTheme);
        refreshActionBarAppearance();
        refreshStatusBarBorder();
        refreshAllIcons();
        updateBundleStatusLabel(bundleExplorerPanel.getLatestSnapshot());
        preferences.setDarkTheme(darkTheme);
    }

    private void refreshAllIcons() {
        Color accentForeground = UIManager.getColor("Button.default.foreground");
        if (accentForeground == null) {
            accentForeground = Color.WHITE;
        }
        newBundleButton.setIcon(StudioUiIcons.loadTinted(
                StudioUiIcons.UiIcon.NEW_BUNDLE, StudioUiIcons.ACTION_ICON_SIZE, accentForeground));
        newRuleButton.setIcon(StudioUiIcons.load(
                StudioUiIcons.UiIcon.NEW_RULE, StudioUiIcons.ACTION_ICON_SIZE, darkTheme));
        openBundleButton.setIcon(StudioUiIcons.load(
                StudioUiIcons.UiIcon.OPEN_DIRECTORY, StudioUiIcons.ACTION_ICON_SIZE, darkTheme));
        saveAllButton.setIcon(StudioUiIcons.load(
                StudioUiIcons.UiIcon.SAVE_ALL, StudioUiIcons.ACTION_ICON_SIZE, darkTheme));
        revalidateButton.setIcon(StudioUiIcons.load(
                StudioUiIcons.UiIcon.REVALIDATE, StudioUiIcons.ACTION_ICON_SIZE, darkTheme));
        triggerReloadButton.setIcon(StudioUiIcons.load(
                StudioUiIcons.UiIcon.TRIGGER_RELOAD, StudioUiIcons.ACTION_ICON_SIZE, darkTheme));

        if (darkTheme) {
            themeToggleButton.setText("Light Mode");
            themeToggleButton.setIcon(StudioUiIcons.load(
                    StudioUiIcons.UiIcon.LIGHT_MODE, StudioUiIcons.ACTION_ICON_SIZE, true));
        } else {
            themeToggleButton.setText("Dark Mode");
            themeToggleButton.setIcon(StudioUiIcons.load(
                    StudioUiIcons.UiIcon.DARK_MODE, StudioUiIcons.ACTION_ICON_SIZE, false));
        }

        if (tabbedPane.getTabCount() >= 4) {
            tabbedPane.setIconAt(0, StudioUiIcons.load(
                    StudioUiIcons.UiIcon.TAB_EXPLORER, StudioUiIcons.TAB_ICON_SIZE, darkTheme));
            tabbedPane.setIconAt(1, StudioUiIcons.load(
                    StudioUiIcons.UiIcon.TAB_AUTHORING, StudioUiIcons.TAB_ICON_SIZE, darkTheme));
            tabbedPane.setIconAt(2, StudioUiIcons.load(
                    StudioUiIcons.UiIcon.TAB_DRY_RUN, StudioUiIcons.TAB_ICON_SIZE, darkTheme));
            tabbedPane.setIconAt(3, StudioUiIcons.load(
                    StudioUiIcons.UiIcon.TAB_AUDIT, StudioUiIcons.TAB_ICON_SIZE, darkTheme));
        }
    }

    private void triggerAgentReload() {
        List<Path> rootPaths = bundleExplorerPanel.getRootPaths();
        ReloadTriggerHelper.TriggerReloadResult result = ReloadTriggerHelper.touchReloadTriggers(rootPaths);
        if (result.isEmpty()) {
            bundleStatusLabel.setText("No bundle roots configured for .reload trigger");
            bundleStatusLabel.setForeground(STATUS_ERROR_COLOR);
            JOptionPane.showMessageDialog(
                    this,
                    "Add at least one bundle directory or bundle.toml root before triggering reload.",
                    "Trigger Reload",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (result.getErrors().isEmpty()) {
            int count = result.getTouchedFiles().size();
            String noun;
            if (count == 1) {
                noun = "trigger file";
            } else {
                noun = "trigger files";
            }
            bundleStatusLabel.setText("Touched " + count + " .reload " + noun + " to signal agent reload");
            bundleStatusLabel.setForeground(STATUS_PASS_COLOR);
            return;
        }
        bundleStatusLabel.setText("Trigger reload completed with " + result.getErrors().size() + " error(s)");
        bundleStatusLabel.setForeground(STATUS_ERROR_COLOR);
        StringBuilder message = new StringBuilder();
        if (!result.getTouchedFiles().isEmpty()) {
            message.append("Touched ").append(result.getTouchedFiles().size())
                    .append(" .reload file(s), but some roots failed:\n\n");
        } else {
            message.append("Failed to touch .reload trigger file(s):\n\n");
        }
        for (String error : result.getErrors()) {
            message.append("- ").append(error).append('\n');
        }
        JOptionPane.showMessageDialog(
                this,
                message.toString().trim(),
                "Trigger Reload Error",
                JOptionPane.ERROR_MESSAGE);
    }

    private void updateUdpStatusLabel() {
        udpStatusLabel.setText(liveAuditViewerPanel.getStatusSummary());
    }

    public boolean requestShutdown() {
        if (!ruleAuthoringPanel.confirmCloseAllDirtyTabs(this)) {
            return false;
        }
        liveAuditViewerPanel.stopListeningAndTimer();
        preferences.setDarkTheme(darkTheme);
        preferences.setBundlePaths(bundleExplorerPanel.getRootPaths());
        preferences.setTestModeEnabled(bundleExplorerPanel.isTestModeEnabled());
        preferences.setUdpPort(liveAuditViewerPanel.getConfiguredPortOrDefault(preferences.getUdpPort()));
        dispose();
        return true;
    }

    public void shutdown() {
        requestShutdown();
    }

    public void showAboutDialog() {
        String version = resolveStudioVersion();
        String message = "<html><div style='width:280px;'>"
                + "<b style='font-size:13px;'>ByteRules Studio</b><br>"
                + "Version " + DialogFormHelper.escapeHtml(version) + "<br><br>"
                + "Desktop companion for exploring, authoring, dry-running, and monitoring ByteRules bundles."
                + "</div></html>";
        JOptionPane.showMessageDialog(
                this,
                message,
                "About ByteRules Studio",
                JOptionPane.INFORMATION_MESSAGE,
                StudioAppIcon.loadAboutIcon(64));
    }

    private static String resolveStudioVersion() {
        Package pkg = StudioMainFrame.class.getPackage();
        if (pkg != null) {
            String implVersion = pkg.getImplementationVersion();
            if (implVersion != null && !implVersion.trim().isEmpty()) {
                return implVersion.trim();
            }
        }
        return "dev";
    }
}
