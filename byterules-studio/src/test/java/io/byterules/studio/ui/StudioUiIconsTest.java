package io.byterules.studio.ui;

import org.junit.jupiter.api.Test;

import javax.swing.Icon;
import java.awt.Color;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class StudioUiIconsTest {

    @Test
    void allUiIconsLoadAndRenderInLightDarkAndCustomTint() {
        for (StudioUiIcons.UiIcon uiIcon : StudioUiIcons.UiIcon.values()) {
            Icon lightIcon = StudioUiIcons.load(uiIcon, StudioUiIcons.ACTION_ICON_SIZE, false);
            assertNotNull(lightIcon, "Light icon should load for " + uiIcon);
            assertEquals(16, lightIcon.getIconWidth(), "Width for light " + uiIcon);
            assertEquals(16, lightIcon.getIconHeight(), "Height for light " + uiIcon);

            Icon darkIcon = StudioUiIcons.load(uiIcon, StudioUiIcons.ACTION_ICON_SIZE, true);
            assertNotNull(darkIcon, "Dark icon should load for " + uiIcon);
            assertEquals(16, darkIcon.getIconWidth(), "Width for dark " + uiIcon);
            assertEquals(16, darkIcon.getIconHeight(), "Height for dark " + uiIcon);

            Icon accentIcon = StudioUiIcons.loadTinted(uiIcon, StudioUiIcons.ACTION_ICON_SIZE, Color.WHITE);
            assertNotNull(accentIcon, "Accent-tinted icon should load for " + uiIcon);
            assertEquals(16, accentIcon.getIconWidth(), "Width for accent " + uiIcon);
            assertEquals(16, accentIcon.getIconHeight(), "Height for accent " + uiIcon);
        }
    }
}
