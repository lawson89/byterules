package io.byterules.studio.ui;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleMode;
import io.byterules.studio.authoring.StarterBundleIcon;
import io.byterules.studio.bundles.BundleEntry;

import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Safe loader and bounded LRU cache for embedded bundle icons (.svg and .png)
 * and theme-aware monochrome starter fallback icons.
 */
public final class BundleIconLoader {

    /** Standard icon size in pixels for tree nodes. */
    public static final int TREE_ICON_SIZE = 16;
    /** Standard icon size in pixels for the bundle inspector header. */
    public static final int INSPECTOR_ICON_SIZE = 24;
    /** Maximum permitted icon file size in bytes. */
    public static final long MAX_ICON_FILE_BYTES = StarterBundleIcon.MAX_ICON_FILE_BYTES;
    private static final int MAX_CACHE_ENTRIES = 256;

    private final Map<FileCacheKey, Icon> fileCache = createLruCache();
    private final Map<StarterCacheKey, Icon> starterCache = createLruCache();

    /**
     * Loads the icon for a {@link BundleEntry}, falling back to a theme-tinted mode icon if none
     * is configured or loading fails.
     */
    public Icon loadBundleIcon(BundleEntry entry, int size, boolean darkTheme) {
        RuleMode mode = null;
        if (entry != null && entry.getBundle() != null && entry.getBundle().getMetadata() != null) {
            RuleBundle bundle = entry.getBundle();
            BundleMetadata metadata = bundle.getMetadata();
            mode = metadata.getDefaultMode();
            Optional<Path> iconPath = metadata.findIconPath();
            if (iconPath.isPresent()) {
                Icon loaded = loadIconFromFile(iconPath.get(), size, darkTheme);
                if (loaded != null) {
                    return loaded;
                }
            }
        }
        return loadFallbackIcon(mode, size, darkTheme);
    }

    /**
     * Safely decodes an {@code .svg} or {@code .png} icon file up to {@link #MAX_ICON_FILE_BYTES}
     * with LRU caching keyed by path, timestamp, size, and theme.
     */
    public Icon loadIconFromFile(Path iconPath, int size, boolean darkTheme) {
        if (iconPath == null || size <= 0) {
            return null;
        }
        try {
            Path normalized = iconPath.toAbsolutePath().normalize();
            if (!Files.isRegularFile(normalized) || !Files.isReadable(normalized)) {
                return null;
            }
            Path fileNamePath = normalized.getFileName();
            if (fileNamePath == null) {
                return null;
            }
            String fileName = fileNamePath.toString().toLowerCase(Locale.ROOT);
            if (!StarterBundleIcon.isSupportedIconExtension(fileName)) {
                return null;
            }
            long fileSize = Files.size(normalized);
            if (fileSize <= 0L || fileSize > MAX_ICON_FILE_BYTES) {
                return null;
            }
            long lastModifiedMillis = Files.getLastModifiedTime(normalized).toMillis();
            FileCacheKey key = new FileCacheKey(normalized, lastModifiedMillis, fileSize, size, darkTheme);

            synchronized (fileCache) {
                if (fileCache.containsKey(key)) {
                    return fileCache.get(key);
                }
            }

            Icon decoded;
            if (fileName.endsWith(".svg")) {
                decoded = decodeSvgFile(normalized, size);
            } else {
                decoded = decodePngFile(normalized, size);
            }

            if (decoded != null) {
                synchronized (fileCache) {
                    fileCache.put(key, decoded);
                }
            }
            return decoded;
        } catch (IOException ex) {
            return null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** Loads and caches a bundled {@link StarterBundleIcon} tinted for the active theme. */
    public Icon loadStarterIcon(StarterBundleIcon starter, int size, boolean darkTheme) {
        if (starter == null || size <= 0) {
            return null;
        }
        StarterCacheKey key = new StarterCacheKey(starter, size, darkTheme);
        synchronized (starterCache) {
            if (starterCache.containsKey(key)) {
                return starterCache.get(key);
            }
        }
        try {
            FlatSVGIcon svg = new FlatSVGIcon(starter.getResourcePath(), size, size, StarterBundleIcon.class.getClassLoader());
            if (!svg.hasFound()) {
                return null;
            }
            final Color tint = StudioThemeColors.iconTint(darkTheme);
            svg.setColorFilter(new FlatSVGIcon.ColorFilter(new Function<Color, Color>() {
                @Override
                public Color apply(Color color) {
                    return tint;
                }
            }));
            StudioThemeColors.sanityRenderIcon(svg, size);
            synchronized (starterCache) {
                starterCache.put(key, svg);
            }
            return svg;
        } catch (Throwable ex) {
            return null;
        }
    }

    /** Returns the theme-tinted default fallback icon corresponding to {@code mode}. */
    public Icon loadFallbackIcon(RuleMode mode, int size, boolean darkTheme) {
        StarterBundleIcon fallback;
        if (mode == RuleMode.TEST) {
            fallback = StarterBundleIcon.FLASK;
        } else if (mode == RuleMode.SECURITY) {
            fallback = StarterBundleIcon.SHIELD;
        } else {
            fallback = StarterBundleIcon.PACKAGE;
        }
        return loadStarterIcon(fallback, size, darkTheme);
    }

    /** Clears all cached file and starter icons. */
    public void clearCache() {
        synchronized (fileCache) {
            fileCache.clear();
        }
        synchronized (starterCache) {
            starterCache.clear();
        }
    }

    private static Icon decodeSvgFile(Path normalized, int size) {
        try {
            FlatSVGIcon raw = new FlatSVGIcon(normalized.toFile());
            FlatSVGIcon derived = raw.derive(size, size);
            if (!derived.hasFound()) {
                return null;
            }
            StudioThemeColors.sanityRenderIcon(derived, size);
            return derived;
        } catch (Throwable ex) {
            return null;
        }
    }

    private static Icon decodePngFile(Path normalized, int size) {
        try {
            BufferedImage source = ImageIO.read(normalized.toFile());
            if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
                return null;
            }
            BufferedImage scaled = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = scaled.createGraphics();
            try {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                int srcWidth = source.getWidth();
                int srcHeight = source.getHeight();
                double scaleX = (double) size / (double) srcWidth;
                double scaleY = (double) size / (double) srcHeight;
                double scale = Math.min(scaleX, scaleY);
                int drawWidth = Math.max(1, (int) Math.round(srcWidth * scale));
                int drawHeight = Math.max(1, (int) Math.round(srcHeight * scale));
                int drawX = (size - drawWidth) / 2;
                int drawY = (size - drawHeight) / 2;

                g2.drawImage(source, drawX, drawY, drawWidth, drawHeight, null);
            } finally {
                g2.dispose();
            }
            return new ImageIcon(scaled);
        } catch (Throwable ex) {
            return null;
        }
    }

    private static <K, V> Map<K, V> createLruCache() {
        return new LinkedHashMap<K, V>(32, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > MAX_CACHE_ENTRIES;
            }
        };
    }

    private static final class FileCacheKey {
        private final Path normalizedPath;
        private final long lastModifiedMillis;
        private final long fileSize;
        private final int size;
        private final boolean darkTheme;

        private FileCacheKey(Path normalizedPath, long lastModifiedMillis, long fileSize, int size, boolean darkTheme) {
            this.normalizedPath = normalizedPath;
            this.lastModifiedMillis = lastModifiedMillis;
            this.fileSize = fileSize;
            this.size = size;
            this.darkTheme = darkTheme;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof FileCacheKey)) {
                return false;
            }
            FileCacheKey that = (FileCacheKey) o;
            return lastModifiedMillis == that.lastModifiedMillis
                    && fileSize == that.fileSize
                    && size == that.size
                    && darkTheme == that.darkTheme
                    && Objects.equals(normalizedPath, that.normalizedPath);
        }

        @Override
        public int hashCode() {
            return Objects.hash(normalizedPath, Long.valueOf(lastModifiedMillis), Long.valueOf(fileSize),
                    Integer.valueOf(size), Boolean.valueOf(darkTheme));
        }
    }

    private static final class StarterCacheKey {
        private final StarterBundleIcon icon;
        private final int size;
        private final boolean darkTheme;

        private StarterCacheKey(StarterBundleIcon icon, int size, boolean darkTheme) {
            this.icon = icon;
            this.size = size;
            this.darkTheme = darkTheme;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof StarterCacheKey)) {
                return false;
            }
            StarterCacheKey that = (StarterCacheKey) o;
            return size == that.size
                    && darkTheme == that.darkTheme
                    && icon == that.icon;
        }

        @Override
        public int hashCode() {
            return Objects.hash(icon, Integer.valueOf(size), Boolean.valueOf(darkTheme));
        }
    }
}
