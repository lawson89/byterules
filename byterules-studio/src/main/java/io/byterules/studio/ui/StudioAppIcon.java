package io.byterules.studio.ui;

import com.formdev.flatlaf.extras.FlatSVGIcon;

import javax.swing.Icon;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Loads and rasterizes the ByteRules Studio vector application icon for window title bars,
 * taskbars, system Docks, and the About dialog.
 */
public final class StudioAppIcon {

    static final String RESOURCE_PATH = "io/byterules/studio/icons/app-icon.svg";
    public static final int DOCK_ICON_SIZE = 512;
    private static final int[] WINDOW_ICON_SIZES = {16, 32, 64, 128, 256, 512};

    private StudioAppIcon() {
    }

    public static BufferedImage loadIcon(int size) {
        if (size <= 0) {
            throw new IllegalArgumentException("Icon size must be positive: " + size);
        }
        FlatSVGIcon svg = loadValidatedSvgIcon(size);
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = image.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            svg.paintIcon(null, g2, 0, 0);
        } finally {
            g2.dispose();
        }
        return image;
    }

    public static List<Image> loadWindowIcons() {
        List<Image> icons = new ArrayList<Image>(WINDOW_ICON_SIZES.length);
        for (int size : WINDOW_ICON_SIZES) {
            icons.add(loadIcon(size));
        }
        return Collections.unmodifiableList(icons);
    }

    public static Image loadDockIcon() {
        return loadIcon(DOCK_ICON_SIZE);
    }

    public static Icon loadAboutIcon(int size) {
        if (size <= 0) {
            throw new IllegalArgumentException("Icon size must be positive: " + size);
        }
        return loadValidatedSvgIcon(size);
    }

    private static FlatSVGIcon loadValidatedSvgIcon(int size) {
        FlatSVGIcon svg = new FlatSVGIcon(RESOURCE_PATH, size, size, StudioAppIcon.class.getClassLoader());
        if (!svg.hasFound()) {
            throw new IllegalStateException("Missing ByteRules Studio app icon resource: " + RESOURCE_PATH);
        }
        return svg;
    }
}
