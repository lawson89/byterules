package io.byterules.studio.ui;

import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleMode;
import io.byterules.studio.authoring.StarterBundleIcon;
import io.byterules.studio.bundles.BundleEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import javax.swing.Icon;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BundleIconLoaderTest {

    @TempDir
    Path tempDir;

    @Test
    void allStarterIconsExistOnClasspathAndRenderInBothThemes() throws IOException {
        BundleIconLoader loader = new BundleIconLoader();
        for (StarterBundleIcon starter : StarterBundleIcon.values()) {
            try (InputStream stream = starter.openStream()) {
                assertNotNull(stream, "Missing starter icon resource: " + starter.getResourcePath());
            }
            assertTrue(starter.getId() != null && !starter.getId().trim().isEmpty(),
                    "Starter icon id must be non-blank: " + starter);
            assertTrue(StarterBundleIcon.isSupportedIconExtension(starter.getResourcePath()),
                    "Starter icon must have supported extension: " + starter.getResourcePath());

            Icon light = loader.loadStarterIcon(starter, BundleIconLoader.TREE_ICON_SIZE, false);
            assertNotNull(light, "Light starter icon failed to load: " + starter.getId());
            assertEquals(BundleIconLoader.TREE_ICON_SIZE, light.getIconWidth());
            assertEquals(BundleIconLoader.TREE_ICON_SIZE, light.getIconHeight());

            Icon dark = loader.loadStarterIcon(starter, BundleIconLoader.INSPECTOR_ICON_SIZE, true);
            assertNotNull(dark, "Dark starter icon failed to load: " + starter.getId());
            assertEquals(BundleIconLoader.INSPECTOR_ICON_SIZE, dark.getIconWidth());
            assertEquals(BundleIconLoader.INSPECTOR_ICON_SIZE, dark.getIconHeight());
        }
    }

    @Test
    void loadsValidSvgAndPngFilesAndInvalidatesCacheOnChangeOrClear() throws IOException {
        BundleIconLoader loader = new BundleIconLoader();

        Path svgFile = tempDir.resolve("custom.svg");
        String svgV1 = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 24 24\" width=\"24\" height=\"24\">"
                + "<rect x=\"2\" y=\"2\" width=\"20\" height=\"20\" fill=\"#336699\"/></svg>";
        Files.write(svgFile, svgV1.getBytes(StandardCharsets.UTF_8));

        Icon svgIcon1 = loader.loadIconFromFile(svgFile, BundleIconLoader.TREE_ICON_SIZE, false);
        Icon svgIcon2 = loader.loadIconFromFile(svgFile, BundleIconLoader.TREE_ICON_SIZE, false);
        assertNotNull(svgIcon1);
        assertEquals(16, svgIcon1.getIconWidth());
        assertEquals(16, svgIcon1.getIconHeight());
        assertSame(svgIcon1, svgIcon2);

        String svgV2 = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 24 24\" width=\"24\" height=\"24\">"
                + "<circle cx=\"12\" cy=\"12\" r=\"10\" fill=\"#CC3333\"/></svg>";
        Files.write(svgFile, svgV2.getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(svgFile, FileTime.fromMillis(Files.getLastModifiedTime(svgFile).toMillis() + 5000L));

        Icon svgIconUpdated = loader.loadIconFromFile(svgFile, BundleIconLoader.TREE_ICON_SIZE, false);
        assertNotNull(svgIconUpdated);
        assertNotSame(svgIcon1, svgIconUpdated);

        loader.clearCache();
        Icon svgIconAfterClear = loader.loadIconFromFile(svgFile, BundleIconLoader.TREE_ICON_SIZE, false);
        assertNotNull(svgIconAfterClear);
        assertNotSame(svgIconUpdated, svgIconAfterClear);

        Path pngFile = writeTestPng(tempDir.resolve("custom.png"), 64, 32, Color.BLUE);
        Icon pngIcon = loader.loadIconFromFile(pngFile, BundleIconLoader.INSPECTOR_ICON_SIZE, false);
        assertNotNull(pngIcon);
        assertEquals(24, pngIcon.getIconWidth());
        assertEquals(24, pngIcon.getIconHeight());
    }

    @Test
    void returnsNullForMissingCorruptEmptyUnsupportedAndOversizedFiles() throws IOException {
        BundleIconLoader loader = new BundleIconLoader();

        assertNull(loader.loadIconFromFile(null, 16, false));
        assertNull(loader.loadIconFromFile(tempDir.resolve("does-not-exist.svg"), 16, false));

        Path unsupported = tempDir.resolve("notes.txt");
        Files.write(unsupported, "not an icon".getBytes(StandardCharsets.UTF_8));
        assertNull(loader.loadIconFromFile(unsupported, 16, false));

        Path emptySvg = tempDir.resolve("empty.svg");
        Files.write(emptySvg, new byte[0]);
        assertNull(loader.loadIconFromFile(emptySvg, 16, false));

        Path corruptSvg = tempDir.resolve("corrupt.svg");
        Files.write(corruptSvg, "<svg><unclosed".getBytes(StandardCharsets.UTF_8));
        assertNull(loader.loadIconFromFile(corruptSvg, 16, false));

        Path corruptPng = tempDir.resolve("corrupt.png");
        Files.write(corruptPng, "not-a-png-stream".getBytes(StandardCharsets.UTF_8));
        assertNull(loader.loadIconFromFile(corruptPng, 16, false));

        Path oversizedSvg = tempDir.resolve("huge.svg");
        byte[] oversized = new byte[(int) BundleIconLoader.MAX_ICON_FILE_BYTES + 1];
        Files.write(oversizedSvg, oversized);
        assertNull(loader.loadIconFromFile(oversizedSvg, 16, false));
    }

    @Test
    void selectsFallbackIconByRuleModeWhenIconMissingOrCorrupt() throws IOException {
        BundleIconLoader loader = new BundleIconLoader();
        Icon testFallback = loader.loadFallbackIcon(RuleMode.TEST, 16, false);
        Icon securityFallback = loader.loadFallbackIcon(RuleMode.SECURITY, 16, false);
        Icon neutralFallback = loader.loadFallbackIcon(null, 16, false);

        assertSame(loader.loadStarterIcon(StarterBundleIcon.FLASK, 16, false), testFallback);
        assertSame(loader.loadStarterIcon(StarterBundleIcon.SHIELD, 16, false), securityFallback);
        assertSame(loader.loadStarterIcon(StarterBundleIcon.PACKAGE, 16, false), neutralFallback);

        Path bundleDir = tempDir.resolve("corrupt-icon-bundle");
        Files.createDirectories(bundleDir);
        Files.write(bundleDir.resolve("icon.svg"), "<svg><broken".getBytes(StandardCharsets.UTF_8));
        String manifest = "[bundle]\n"
                + "id = \"io.example.test\"\n"
                + "name = \"Test Bundle\"\n"
                + "version = \"1.0.0\"\n"
                + "icon = \"icon.svg\"\n"
                + "default_mode = \"TEST\"\n";
        Files.write(bundleDir.resolve("bundle.toml"), manifest.getBytes(StandardCharsets.UTF_8));

        RuleBundle bundle = new BundleLoader().loadBundle(bundleDir, true);
        BundleEntry entry = new BundleEntry(bundleDir, bundle.getManifestFile(), bundle, true, 0, null, manifest);
        Icon resolved = loader.loadBundleIcon(entry, 16, false);
        assertNotNull(resolved);
        assertSame(testFallback, resolved);
        assertTrue(resolved.getIconWidth() == 16);
    }

    private static Path writeTestPng(Path target, int width, int height, Color color) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = image.createGraphics();
        try {
            g2.setColor(color);
            g2.fillRect(0, 0, width, height);
        } finally {
            g2.dispose();
        }
        ImageIO.write(image, "png", target.toFile());
        return target;
    }
}
