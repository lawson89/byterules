package io.byterules.studio.ui;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.awt.Event;
import java.awt.GraphicsEnvironment;
import java.awt.event.InputEvent;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudioPlatformSupportTest {

    @Test
    void isMacOsNameRecognizesMacVariantsOnly() {
        assertTrue(StudioPlatformSupport.isMacOsName("Mac OS X"));
        assertTrue(StudioPlatformSupport.isMacOsName("macOS"));
        assertTrue(StudioPlatformSupport.isMacOsName("Darwin"));
        assertTrue(StudioPlatformSupport.isMacOsName("  mac os x  "));

        assertFalse(StudioPlatformSupport.isMacOsName("Linux"));
        assertFalse(StudioPlatformSupport.isMacOsName("Windows 11"));
        assertFalse(StudioPlatformSupport.isMacOsName(""));
        assertFalse(StudioPlatformSupport.isMacOsName(null));
    }

    @Test
    void configureEarlyMacPropertiesSetsAndSkipsAppropriately() {
        String prevScreenMenuBar = System.getProperty(StudioPlatformSupport.PROP_USE_SCREEN_MENU_BAR);
        String prevAppName = System.getProperty(StudioPlatformSupport.PROP_APPLICATION_NAME);
        String prevAppearance = System.getProperty(StudioPlatformSupport.PROP_APPLICATION_APPEARANCE);
        try {
            clearMacProperties();

            StudioPlatformSupport.configureEarlyMacProperties(true, false);
            assertNull(System.getProperty(StudioPlatformSupport.PROP_USE_SCREEN_MENU_BAR));
            assertNull(System.getProperty(StudioPlatformSupport.PROP_APPLICATION_NAME));
            assertNull(System.getProperty(StudioPlatformSupport.PROP_APPLICATION_APPEARANCE));

            StudioPlatformSupport.configureEarlyMacProperties(true, true);
            assertEquals("true", System.getProperty(StudioPlatformSupport.PROP_USE_SCREEN_MENU_BAR));
            assertEquals(StudioPlatformSupport.APP_NAME,
                    System.getProperty(StudioPlatformSupport.PROP_APPLICATION_NAME));
            assertEquals(StudioPlatformSupport.APPEARANCE_DARK_AQUA,
                    System.getProperty(StudioPlatformSupport.PROP_APPLICATION_APPEARANCE));

            StudioPlatformSupport.configureEarlyMacProperties(false, true);
            assertEquals("true", System.getProperty(StudioPlatformSupport.PROP_USE_SCREEN_MENU_BAR));
            assertEquals(StudioPlatformSupport.APP_NAME,
                    System.getProperty(StudioPlatformSupport.PROP_APPLICATION_NAME));
            assertEquals(StudioPlatformSupport.APPEARANCE_AQUA,
                    System.getProperty(StudioPlatformSupport.PROP_APPLICATION_APPEARANCE));
        } finally {
            restoreProperty(StudioPlatformSupport.PROP_USE_SCREEN_MENU_BAR, prevScreenMenuBar);
            restoreProperty(StudioPlatformSupport.PROP_APPLICATION_NAME, prevAppName);
            restoreProperty(StudioPlatformSupport.PROP_APPLICATION_APPEARANCE, prevAppearance);
        }
    }

    @Test
    @SuppressWarnings("deprecation")
    void toExtendedModifierMaskMapsLegacyAndModernMasks() {
        assertEquals(InputEvent.META_DOWN_MASK, StudioPlatformSupport.toExtendedModifierMask(Event.META_MASK));
        assertEquals(InputEvent.CTRL_DOWN_MASK, StudioPlatformSupport.toExtendedModifierMask(Event.CTRL_MASK));
        assertEquals(InputEvent.META_DOWN_MASK,
                StudioPlatformSupport.toExtendedModifierMask(InputEvent.META_DOWN_MASK));
        assertEquals(InputEvent.CTRL_DOWN_MASK,
                StudioPlatformSupport.toExtendedModifierMask(InputEvent.CTRL_DOWN_MASK));
        assertEquals(InputEvent.CTRL_DOWN_MASK, StudioPlatformSupport.toExtendedModifierMask(0));
    }

    @Test
    void nullHandlersReturnFalseSafely() {
        assertFalse(StudioPlatformSupport.installDockIcon(null));
        assertFalse(StudioPlatformSupport.registerQuitHandler(null));
        assertFalse(StudioPlatformSupport.registerAboutHandler(null));
    }

    @Test
    void headlessHandlersReturnFalseSafely() {
        Assumptions.assumeTrue(GraphicsEnvironment.isHeadless(), "Requires headless environment");

        assertFalse(StudioPlatformSupport.installDockIcon(StudioAppIcon.loadIcon(32)));
        assertFalse(StudioPlatformSupport.registerQuitHandler(new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return true;
            }
        }));
        assertFalse(StudioPlatformSupport.registerAboutHandler(new Runnable() {
            @Override
            public void run() {
                // No-op for headless test.
            }
        }));
    }

    private static void clearMacProperties() {
        System.clearProperty(StudioPlatformSupport.PROP_USE_SCREEN_MENU_BAR);
        System.clearProperty(StudioPlatformSupport.PROP_APPLICATION_NAME);
        System.clearProperty(StudioPlatformSupport.PROP_APPLICATION_APPEARANCE);
    }

    private static void restoreProperty(String key, String previousValue) {
        if (previousValue == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previousValue);
        }
    }
}
