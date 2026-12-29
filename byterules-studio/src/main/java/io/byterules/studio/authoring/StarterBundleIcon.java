package io.byterules.studio.authoring;

import java.io.InputStream;
import java.util.Locale;

/**
 * Curated catalog of monochrome starter SVG icons shipped with ByteRules Studio.
 * Icons are copied into the scaffolded bundle directory as {@code icon.svg} so
 * bundles remain self-contained and require no Studio-specific schema extensions.
 */
public enum StarterBundleIcon {

    SHIELD("shield", "Shield", "io/byterules/studio/icons/shield.svg"),
    LOCK("lock", "Lock", "io/byterules/studio/icons/lock.svg"),
    DATABASE("database", "Database", "io/byterules/studio/icons/database.svg"),
    GLOBE("globe", "Globe", "io/byterules/studio/icons/globe.svg"),
    TERMINAL("terminal", "Terminal", "io/byterules/studio/icons/terminal.svg"),
    EYE("eye", "Eye", "io/byterules/studio/icons/eye.svg"),
    FLASK("flask", "Flask", "io/byterules/studio/icons/flask.svg"),
    CODE("code", "Code", "io/byterules/studio/icons/code.svg"),
    PACKAGE("package", "Package", "io/byterules/studio/icons/package.svg");

    public static final long MAX_ICON_FILE_BYTES = 256L * 1024L;

    private final String id;
    private final String displayLabel;
    private final String resourcePath;

    StarterBundleIcon(String id, String displayLabel, String resourcePath) {
        this.id = id;
        this.displayLabel = displayLabel;
        this.resourcePath = resourcePath;
    }

    public String getId() {
        return id;
    }

    public String getDisplayLabel() {
        return displayLabel;
    }

    public String getResourcePath() {
        return resourcePath;
    }

    public InputStream openStream() {
        return StarterBundleIcon.class.getClassLoader().getResourceAsStream(resourcePath);
    }

    public static StarterBundleIcon fromId(String id) {
        if (id == null) {
            return null;
        }
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        for (StarterBundleIcon icon : values()) {
            if (icon.id.equals(normalized)) {
                return icon;
            }
        }
        return null;
    }

    public static boolean isSupportedIconExtension(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.trim().toLowerCase(Locale.ROOT);
        return lower.endsWith(".svg") || lower.endsWith(".png");
    }

    @Override
    public String toString() {
        return displayLabel;
    }
}
