package io.byterules.studio.ui;

import com.formdev.flatlaf.extras.FlatSVGIcon;

import javax.swing.Icon;
import java.awt.Color;
import java.util.Objects;
import java.util.function.Function;

/**
 * Loader for theme-aware monochrome SVG icons used in the Studio action bar and workspace tabs.
 */
final class StudioUiIcons {

    static final int ACTION_ICON_SIZE = 16;
    static final int TAB_ICON_SIZE = 16;

    enum UiIcon {
        NEW_BUNDLE("io/byterules/studio/icons/actions/bundle-plus.svg"),
        NEW_RULE("io/byterules/studio/icons/actions/rule-plus.svg"),
        OPEN_DIRECTORY("io/byterules/studio/icons/actions/folder-open.svg"),
        SAVE_ALL("io/byterules/studio/icons/actions/save.svg"),
        REVALIDATE("io/byterules/studio/icons/actions/refresh.svg"),
        TRIGGER_RELOAD("io/byterules/studio/icons/actions/bolt.svg"),
        DARK_MODE("io/byterules/studio/icons/actions/moon.svg"),
        LIGHT_MODE("io/byterules/studio/icons/actions/sun.svg"),
        TAB_EXPLORER("io/byterules/studio/icons/package.svg"),
        TAB_AUTHORING("io/byterules/studio/icons/code.svg"),
        TAB_DRY_RUN("io/byterules/studio/icons/flask.svg"),
        TAB_AUDIT("io/byterules/studio/icons/eye.svg");

        private final String resourcePath;

        UiIcon(String resourcePath) {
            this.resourcePath = resourcePath;
        }

        String getResourcePath() {
            return resourcePath;
        }
    }

    private StudioUiIcons() {
    }

    static Icon load(UiIcon icon, int size, boolean darkTheme) {
        return loadTinted(icon, size, StudioThemeColors.iconTint(darkTheme));
    }

    static Icon loadTinted(UiIcon icon, int size, final Color tint) {
        Objects.requireNonNull(icon, "icon must not be null");
        Objects.requireNonNull(tint, "tint must not be null");
        if (size <= 0) {
            throw new IllegalArgumentException("size must be positive: " + size);
        }
        FlatSVGIcon svg = new FlatSVGIcon(icon.getResourcePath(), size, size, StudioUiIcons.class.getClassLoader());
        if (!svg.hasFound()) {
            throw new IllegalStateException("Missing Studio UI icon resource: " + icon.getResourcePath());
        }
        svg.setColorFilter(new FlatSVGIcon.ColorFilter(new Function<Color, Color>() {
            @Override
            public Color apply(Color color) {
                return tint;
            }
        }));
        StudioThemeColors.sanityRenderIcon(svg, size);
        return svg;
    }
}
