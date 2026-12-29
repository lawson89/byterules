package io.byterules.studio.ui;

import org.junit.jupiter.api.Test;

import javax.swing.Icon;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudioAppIconTest {

    @Test
    void loadIconRendersNonTransparentPixelsAtAllStandardSizes() {
        int[] sizes = {16, 32, 64, 128, 256, 512};
        for (int size : sizes) {
            BufferedImage image = StudioAppIcon.loadIcon(size);
            assertNotNull(image, "Icon should load at size " + size);
            assertEquals(size, image.getWidth());
            assertEquals(size, image.getHeight());
            assertTrue(hasNonTransparentPixel(image), "Icon should render visible pixels at size " + size);
        }
    }

    @Test
    void loadWindowIconsReturnsAllSixMultiResolutionImages() {
        List<Image> icons = StudioAppIcon.loadWindowIcons();
        int[] expectedSizes = {16, 32, 64, 128, 256, 512};
        assertEquals(expectedSizes.length, icons.size());
        for (int i = 0; i < expectedSizes.length; i++) {
            Image image = icons.get(i);
            assertNotNull(image);
            assertEquals(expectedSizes[i], image.getWidth(null));
            assertEquals(expectedSizes[i], image.getHeight(null));
        }
    }

    @Test
    void loadDockIconReturns512Image() {
        Image dockIcon = StudioAppIcon.loadDockIcon();
        assertNotNull(dockIcon);
        assertEquals(StudioAppIcon.DOCK_ICON_SIZE, dockIcon.getWidth(null));
        assertEquals(StudioAppIcon.DOCK_ICON_SIZE, dockIcon.getHeight(null));
        assertTrue(dockIcon instanceof BufferedImage);
        assertTrue(hasNonTransparentPixel((BufferedImage) dockIcon));
    }

    @Test
    void loadAboutIconReturnsValidatedIcon() {
        Icon aboutIcon = StudioAppIcon.loadAboutIcon(64);
        assertNotNull(aboutIcon);
        assertEquals(64, aboutIcon.getIconWidth());
        assertEquals(64, aboutIcon.getIconHeight());
    }

    @Test
    void invalidSizesThrowIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            @Override
            public void execute() {
                StudioAppIcon.loadIcon(0);
            }
        });
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            @Override
            public void execute() {
                StudioAppIcon.loadIcon(-1);
            }
        });
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            @Override
            public void execute() {
                StudioAppIcon.loadAboutIcon(0);
            }
        });
    }

    private static boolean hasNonTransparentPixel(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int alpha = (image.getRGB(x, y) >>> 24) & 0xFF;
                if (alpha > 0) {
                    return true;
                }
            }
        }
        return false;
    }
}
