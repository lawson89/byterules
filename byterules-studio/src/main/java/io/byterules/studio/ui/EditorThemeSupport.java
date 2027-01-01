package io.byterules.studio.ui;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rsyntaxtextarea.Theme;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Synchronizes RSyntaxTextArea themes with FlatLaf Light/Dark mode and maps file extensions to syntax styles.
 */
public final class EditorThemeSupport {

    private static final String LIGHT_THEME_RESOURCE = "/org/fife/ui/rsyntaxtextarea/themes/default.xml";
    private static final String DARK_THEME_RESOURCE = "/org/fife/ui/rsyntaxtextarea/themes/dark.xml";

    private EditorThemeSupport() {
    }

    /**
     * Applies the bundled light or dark RSyntaxTextArea XML theme to {@code textArea}.
     *
     * @param textArea editor component (no-op when {@code null})
     * @param darkTheme {@code true} for dark theme, {@code false} for light theme
     */
    public static void applyTheme(RSyntaxTextArea textArea, boolean darkTheme) {
        if (textArea == null) {
            return;
        }
        String resource;
        if (darkTheme) {
            resource = DARK_THEME_RESOURCE;
        } else {
            resource = LIGHT_THEME_RESOURCE;
        }
        try (InputStream stream = EditorThemeSupport.class.getResourceAsStream(resource)) {
            if (stream != null) {
                Theme theme = Theme.load(stream);
                theme.apply(textArea);
            }
        } catch (IOException ignored) {
            // Fall back to RSyntaxTextArea default colors if theme resource cannot be loaded.
        }
    }

    /**
     * Selects the RSyntaxTextArea syntax style constant corresponding to {@code path}'s extension.
     *
     * @param path file path (may be {@code null})
     * @return the matching syntax style constant
     */
    public static String syntaxStyleForPath(Path path) {
        if (path == null || path.getFileName() == null) {
            return SyntaxConstants.SYNTAX_STYLE_NONE;
        }
        String fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (fileName.endsWith(".java")) {
            return SyntaxConstants.SYNTAX_STYLE_JAVA;
        }
        if (fileName.endsWith(".jexl")) {
            return SyntaxConstants.SYNTAX_STYLE_JAVASCRIPT;
        }
        if (fileName.endsWith(".toml")) {
            return SyntaxConstants.SYNTAX_STYLE_INI;
        }
        if (fileName.endsWith(".json")) {
            return SyntaxConstants.SYNTAX_STYLE_JSON;
        }
        return SyntaxConstants.SYNTAX_STYLE_NONE;
    }
}
