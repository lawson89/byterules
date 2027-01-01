package io.byterules.studio.authoring;

import java.io.InputStream;
import java.util.Locale;

/**
 * Curated catalog of monochrome starter SVG icons shipped with ByteRules Studio.
 * Icons are copied into the scaffolded bundle directory as {@code icon.svg} so
 * bundles remain self-contained and require no Studio-specific schema extensions.
 */
public enum StarterBundleIcon {

    /** Shield icon representing security policies. */
    SHIELD("shield", "Shield", "io/byterules/studio/icons/shield.svg"),
    /** Lock icon representing access control or cryptography rules. */
    LOCK("lock", "Lock", "io/byterules/studio/icons/lock.svg"),
    /** Database icon representing JDBC or SQL rules. */
    DATABASE("database", "Database", "io/byterules/studio/icons/database.svg"),
    /** Globe icon representing HTTP or network rules. */
    GLOBE("globe", "Globe", "io/byterules/studio/icons/globe.svg"),
    /** Terminal icon representing command execution rules. */
    TERMINAL("terminal", "Terminal", "io/byterules/studio/icons/terminal.svg"),
    /** Eye icon representing observability or auditing rules. */
    EYE("eye", "Eye", "io/byterules/studio/icons/eye.svg"),
    /** Flask icon representing testing or fault-injection rules. */
    FLASK("flask", "Flask", "io/byterules/studio/icons/flask.svg"),
    /** Code icon representing general application rules. */
    CODE("code", "Code", "io/byterules/studio/icons/code.svg"),
    /** Package icon representing generic rule bundles. */
    PACKAGE("package", "Package", "io/byterules/studio/icons/package.svg");

    /** Maximum permitted icon file size in bytes (256 KiB). */
    public static final long MAX_ICON_FILE_BYTES = 256L * 1024L;

    private final String id;
    private final String displayLabel;
    private final String resourcePath;

    StarterBundleIcon(String id, String displayLabel, String resourcePath) {
        this.id = id;
        this.displayLabel = displayLabel;
        this.resourcePath = resourcePath;
    }

    /** Returns the stable icon identifier. */
    public String getId() {
        return id;
    }

    /** Returns the human-readable display label. */
    public String getDisplayLabel() {
        return displayLabel;
    }

    /** Returns the classpath resource path to the bundled SVG asset. */
    public String getResourcePath() {
        return resourcePath;
    }

    /** Opens an input stream for the bundled SVG resource, or {@code null} if missing. */
    public InputStream openStream() {
        return StarterBundleIcon.class.getClassLoader().getResourceAsStream(resourcePath);
    }

    /**
     * Returns {@code true} if {@code fileName} ends with a supported icon extension ({@code .svg}
     * or {@code .png}, case-insensitive).
     *
     * @param fileName candidate filename (may be {@code null})
     * @return {@code true} if supported
     */
    public static boolean isSupportedIconExtension(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.trim().toLowerCase(Locale.ROOT);
        return lower.endsWith(".svg") || lower.endsWith(".png");
    }

    /** {@inheritDoc} */
    @Override
    public String toString() {
        return displayLabel;
    }
}
