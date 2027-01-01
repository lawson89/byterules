package io.byterules.studio;

import io.byterules.studio.ui.StudioAppIcon;
import io.byterules.studio.ui.StudioMainFrame;
import io.byterules.studio.ui.StudioPlatformSupport;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Main entry point for ByteRules Studio desktop companion.
 */
public final class ByteRulesStudioApp {

    private ByteRulesStudioApp() {
    }

    /**
     * Launches the ByteRules Studio Swing application using CLI arguments and persisted preferences.
     *
     * @param args optional command-line arguments parsed by {@link StudioCliArgs#parse(String[])}
     */
    public static void main(String[] args) {
        StudioCliArgs cliArgs = StudioCliArgs.parse(args);
        if (cliArgs.isHelpRequested()) {
            System.out.print(StudioCliArgs.usageText());
            System.exit(0);
            return;
        }
        if (cliArgs.getErrorMessage() != null) {
            System.err.println("Error: " + cliArgs.getErrorMessage());
            System.err.print(StudioCliArgs.usageText());
            System.exit(2);
            return;
        }

        final StudioPreferences preferences = new StudioPreferences();
        final List<Path> initialBundlePaths;
        if (!cliArgs.getBundlePaths().isEmpty()) {
            initialBundlePaths = cliArgs.getBundlePaths();
        } else {
            initialBundlePaths = preferences.getBundlePaths();
        }

        final int initialPort;
        if (cliArgs.isPortExplicit()) {
            initialPort = cliArgs.getUdpPort();
        } else {
            initialPort = preferences.getUdpPort();
        }

        final boolean darkTheme = preferences.isDarkTheme();
        final boolean testModeEnabled = preferences.isTestModeEnabled();

        StudioPlatformSupport.configureEarlyMacProperties(darkTheme);

        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                StudioPlatformSupport.setupLookAndFeel(darkTheme);
                StudioPlatformSupport.installDockIcon(StudioAppIcon.loadDockIcon());
                final StudioMainFrame frame = new StudioMainFrame(
                        preferences,
                        initialBundlePaths,
                        initialPort,
                        testModeEnabled,
                        darkTheme);
                StudioPlatformSupport.registerQuitHandler(new BooleanSupplier() {
                    @Override
                    public boolean getAsBoolean() {
                        return frame.requestShutdown();
                    }
                });
                StudioPlatformSupport.registerAboutHandler(new Runnable() {
                    @Override
                    public void run() {
                        frame.showAboutDialog();
                    }
                });
                frame.setVisible(true);
            }
        });
    }
}
