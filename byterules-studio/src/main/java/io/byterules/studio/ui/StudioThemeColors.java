package io.byterules.studio.ui;

import javax.swing.Icon;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/**
 * Shared semantic colors, monochrome SVG tints, and Look-and-Feel fallback color resolvers
 * for ByteRules Studio panels and renderers.
 */
final class StudioThemeColors {

    static final Color ACTION_BLOCK_COLOR = new Color(220, 75, 75);
    static final Color ACTION_AUDIT_COLOR = new Color(55, 145, 225);
    static final Color ACTION_INJECT_COLOR = new Color(170, 105, 225);

    static final Color STATUS_PASS_COLOR = new Color(46, 155, 86);
    static final Color STATUS_ERROR_COLOR = new Color(210, 70, 70);

    static final Color LIGHT_ICON_TINT = new Color(0x4A, 0x55, 0x68);
    static final Color DARK_ICON_TINT = new Color(0xC5, 0xCC, 0xD6);

    private StudioThemeColors() {
    }

    static Color iconTint(boolean darkTheme) {
        if (darkTheme) {
            return DARK_ICON_TINT;
        }
        return LIGHT_ICON_TINT;
    }

    static void sanityRenderIcon(Icon icon, int size) {
        BufferedImage probe = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = probe.createGraphics();
        try {
            icon.paintIcon(null, g2, 0, 0);
        } finally {
            g2.dispose();
        }
    }

    static Color resolveSeparatorColor() {
        Color color = UIManager.getColor("Separator.foreground");
        if (color == null) {
            color = UIManager.getColor("Component.borderColor");
        }
        if (color == null) {
            color = Color.GRAY;
        }
        return color;
    }

    static Color resolveComponentBorderColor() {
        Color border = UIManager.getColor("Component.borderColor");
        if (border == null) {
            border = new Color(185, 185, 185);
        }
        return border;
    }

    static Color actionForeground(String actionText, Color defaultForeground) {
        if ("BLOCK".equals(actionText)) {
            return ACTION_BLOCK_COLOR;
        }
        if ("AUDIT".equals(actionText)) {
            return ACTION_AUDIT_COLOR;
        }
        if ("INJECT".equals(actionText)) {
            return ACTION_INJECT_COLOR;
        }
        return defaultForeground;
    }
}
