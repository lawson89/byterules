package io.byterules.studio;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

/**
 * Persistent user preferences for ByteRules Studio backed by {@link Preferences}.
 */
public final class StudioPreferences {

    private static final Logger LOGGER = Logger.getLogger(StudioPreferences.class.getName());

    private static final String THEME_LIGHT = "light";
    private static final String THEME_DARK = "dark";

    private static final String KEY_THEME = "theme";
    private static final String KEY_BUNDLE_PATHS = "bundlePaths";
    private static final String KEY_UDP_PORT = "udpPort";
    private static final String KEY_TEST_MODE = "testModeEnabled";

    private final Preferences preferences;

    /** Creates preferences backed by the user preferences node for {@link ByteRulesStudioApp}. */
    public StudioPreferences() {
        this(Preferences.userNodeForPackage(ByteRulesStudioApp.class));
    }

    StudioPreferences(Preferences preferences) {
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
    }

    /** Returns {@code true} if the dark UI theme is selected. */
    public boolean isDarkTheme() {
        String theme = preferences.get(KEY_THEME, THEME_DARK);
        return THEME_DARK.equalsIgnoreCase(theme);
    }

    /** Persists the dark/light UI theme preference. */
    public void setDarkTheme(boolean darkTheme) {
        if (darkTheme) {
            preferences.put(KEY_THEME, THEME_DARK);
        } else {
            preferences.put(KEY_THEME, THEME_LIGHT);
        }
        flushQuietly();
    }

    /** Returns the persisted list of bundle directories or manifest paths. */
    public List<Path> getBundlePaths() {
        String raw = preferences.get(KEY_BUNDLE_PATHS, "");
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String[] lines = raw.split("\r?\n");
        List<Path> paths = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                paths.add(Paths.get(trimmed));
            }
        }
        return Collections.unmodifiableList(paths);
    }

    /** Persists the list of bundle directories or manifest paths. */
    public void setBundlePaths(List<Path> bundlePaths) {
        if (bundlePaths == null || bundlePaths.isEmpty()) {
            preferences.put(KEY_BUNDLE_PATHS, "");
            flushQuietly();
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (Path path : bundlePaths) {
            if (path != null) {
                String value = path.toString().trim();
                if (!value.isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    sb.append(value);
                }
            }
        }
        preferences.put(KEY_BUNDLE_PATHS, sb.toString());
        flushQuietly();
    }

    /** Returns the persisted loopback UDP port, or {@link StudioCliArgs#DEFAULT_UDP_PORT} if unset or invalid. */
    public int getUdpPort() {
        int port = preferences.getInt(KEY_UDP_PORT, StudioCliArgs.DEFAULT_UDP_PORT);
        if (!StudioCliArgs.isValidUdpPort(port)) {
            return StudioCliArgs.DEFAULT_UDP_PORT;
        }
        return port;
    }

    /**
     * Persists the loopback UDP port preference.
     *
     * @param port port number in {@code 1..65535}
     * @throws IllegalArgumentException if {@code port} is out of range
     */
    public void setUdpPort(int port) {
        if (!StudioCliArgs.isValidUdpPort(port)) {
            throw new IllegalArgumentException(
                    "UDP port must be between " + StudioCliArgs.MIN_UDP_PORT
                            + " and " + StudioCliArgs.MAX_UDP_PORT + ", got: " + port);
        }
        preferences.putInt(KEY_UDP_PORT, port);
        flushQuietly();
    }

    /** Returns {@code true} if test-mode rules are enabled in Studio. */
    public boolean isTestModeEnabled() {
        return preferences.getBoolean(KEY_TEST_MODE, false);
    }

    /** Persists whether test-mode rules are enabled in Studio. */
    public void setTestModeEnabled(boolean testModeEnabled) {
        preferences.putBoolean(KEY_TEST_MODE, testModeEnabled);
        flushQuietly();
    }

    private void flushQuietly() {
        try {
            preferences.flush();
        } catch (BackingStoreException ex) {
            LOGGER.log(Level.FINE, "Unable to flush studio preferences", ex);
        }
    }
}
