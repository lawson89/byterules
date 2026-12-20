package io.byterules.studio.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import io.byterules.studio.StudioPreferences;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JTabbedPane;
import javax.swing.JToolBar;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Main Swing + FlatLaf frame for ByteRules Studio.
 */
public final class StudioMainFrame extends JFrame {

    private final StudioPreferences preferences;
    private final BundleExplorerPanel bundleExplorerPanel;
    private final LiveAuditViewerPanel liveAuditViewerPanel;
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

        setPreferredSize(new Dimension(1280, 820));
        setMinimumSize(new Dimension(960, 600));
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);

        this.bundleExplorerPanel = new BundleExplorerPanel(initialBundlePaths, initialTestMode);
        this.liveAuditViewerPanel = new LiveAuditViewerPanel(initialUdpPort);

        initMenuBar();
        initToolBar();
        initTabs();
        wireCallbacks();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown();
            }
        });

        updateThemeButtonText();
        updateUdpStatusLabel();
        pack();
        setLocationRelativeTo(null);
        liveAuditViewerPanel.startListeningIfConfigured();
    }

    private void initMenuBar() {
        JMenuBar menuBar = new JMenuBar();

        JMenu fileMenu = new JMenu("File");
        JMenuItem openDirItem = new JMenuItem("Open Bundle Directory...");
        openDirItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                bundleExplorerPanel.addDirectoryViaChooser();
            }
        });
        JMenuItem revalidateItem = new JMenuItem("Refresh / Revalidate Bundles");
        revalidateItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                bundleExplorerPanel.revalidateBundles();
            }
        });
        JMenuItem exitItem = new JMenuItem("Exit");
        exitItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                shutdown();
            }
        });
        fileMenu.add(openDirItem);
        fileMenu.add(revalidateItem);
        fileMenu.addSeparator();
        fileMenu.add(exitItem);

        JMenu viewMenu = new JMenu("View");
        JMenuItem toggleThemeItem = new JMenuItem("Toggle Light/Dark Theme");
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

        menuBar.add(fileMenu);
        menuBar.add(viewMenu);
        menuBar.add(auditMenu);
        setJMenuBar(menuBar);
    }

    private void initToolBar() {
        JToolBar toolBar = new JToolBar();
        toolBar.setFloatable(false);

        JButton openBundleButton = new JButton("Open Bundle Directory");
        openBundleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                bundleExplorerPanel.addDirectoryViaChooser();
            }
        });

        JButton revalidateButton = new JButton("Revalidate Bundles");
        revalidateButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                bundleExplorerPanel.revalidateBundles();
            }
        });

        themeToggleButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggleTheme();
            }
        });

        udpStatusLabel.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));

        toolBar.add(openBundleButton);
        toolBar.add(revalidateButton);
        toolBar.addSeparator();
        toolBar.add(themeToggleButton);
        toolBar.add(Box.createHorizontalGlue());
        toolBar.add(udpStatusLabel);

        add(toolBar, BorderLayout.NORTH);
    }

    private void initTabs() {
        JTabbedPane tabbedPane = new JTabbedPane();
        tabbedPane.addTab("Bundle Explorer", bundleExplorerPanel);
        tabbedPane.addTab("Live Audit Viewer", liveAuditViewerPanel);
        add(tabbedPane, BorderLayout.CENTER);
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
                preferences.setBundlePaths(bundleExplorerPanel.getRootPaths());
                preferences.setTestModeEnabled(bundleExplorerPanel.isTestModeEnabled());
            }
        });
    }

    private void toggleTheme() {
        darkTheme = !darkTheme;
        if (darkTheme) {
            FlatDarkLaf.setup();
        } else {
            FlatLightLaf.setup();
        }
        FlatLaf.updateUI();
        preferences.setDarkTheme(darkTheme);
        updateThemeButtonText();
    }

    private void updateThemeButtonText() {
        if (darkTheme) {
            themeToggleButton.setText("Switch to Light Theme");
        } else {
            themeToggleButton.setText("Switch to Dark Theme");
        }
    }

    private void updateUdpStatusLabel() {
        udpStatusLabel.setText(liveAuditViewerPanel.getStatusSummary());
    }

    public void shutdown() {
        liveAuditViewerPanel.stopListeningAndTimer();
        preferences.setDarkTheme(darkTheme);
        preferences.setBundlePaths(bundleExplorerPanel.getRootPaths());
        preferences.setTestModeEnabled(bundleExplorerPanel.isTestModeEnabled());
        preferences.setUdpPort(liveAuditViewerPanel.getConfiguredPortOrDefault(preferences.getUdpPort()));
        dispose();
    }
}
