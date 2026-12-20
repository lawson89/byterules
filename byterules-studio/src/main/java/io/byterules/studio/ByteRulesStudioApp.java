package io.byterules.studio;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import io.byterules.studio.ui.StudioMainFrame;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.util.List;

/**
 * Main entry point for ByteRules Studio desktop companion.
 */
public final class ByteRulesStudioApp {

    private ByteRulesStudioApp() {
    }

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

        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (darkTheme) {
                    FlatDarkLaf.setup();
                } else {
                    FlatLightLaf.setup();
                }
                StudioMainFrame frame = new StudioMainFrame(
                        preferences,
                        initialBundlePaths,
                        initialPort,
                        testModeEnabled,
                        darkTheme);
                frame.setVisible(true);
            }
        });
    }
}
