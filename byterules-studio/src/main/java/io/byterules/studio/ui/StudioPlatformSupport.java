package io.byterules.studio.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.formdev.flatlaf.themes.FlatMacLightLaf;
import com.formdev.flatlaf.util.SystemInfo;

import javax.swing.SwingUtilities;
import java.awt.Desktop;
import java.awt.Event;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.BooleanSupplier;

/**
 * Cross-platform desktop integration helpers (including Java 8-compatible reflective macOS support).
 */
public final class StudioPlatformSupport {

    /** Display name used for macOS application menus and window titles. */
    public static final String APP_NAME = "ByteRules Studio";
    static final String PROP_USE_SCREEN_MENU_BAR = "apple.laf.useScreenMenuBar";
    static final String PROP_APPLICATION_NAME = "apple.awt.application.name";
    static final String PROP_APPLICATION_APPEARANCE = "apple.awt.application.appearance";
    static final String APPEARANCE_DARK_AQUA = "NSAppearanceNameDarkAqua";
    static final String APPEARANCE_AQUA = "NSAppearanceNameAqua";

    private StudioPlatformSupport() {
    }

    /** Returns {@code true} when running on macOS. */
    public static boolean isMacOS() {
        return SystemInfo.isMacOS;
    }

    /** Configures early macOS system properties (screen menu bar, app name, and appearance). */
    public static void configureEarlyMacProperties(boolean darkTheme) {
        configureEarlyMacProperties(darkTheme, isMacOS());
    }

    static void configureEarlyMacProperties(boolean darkTheme, boolean macOs) {
        if (!macOs) {
            return;
        }
        System.setProperty(PROP_USE_SCREEN_MENU_BAR, "true");
        System.setProperty(PROP_APPLICATION_NAME, APP_NAME);
        setMacAppearanceProperty(darkTheme);
    }

    private static void setMacAppearanceProperty(boolean darkTheme) {
        if (darkTheme) {
            System.setProperty(PROP_APPLICATION_APPEARANCE, APPEARANCE_DARK_AQUA);
        } else {
            System.setProperty(PROP_APPLICATION_APPEARANCE, APPEARANCE_AQUA);
        }
    }

    /** Installs the FlatLaf Light or Dark look-and-feel. */
    public static void setupLookAndFeel(boolean darkTheme) {
        if (isMacOS()) {
            setMacAppearanceProperty(darkTheme);
            if (darkTheme) {
                FlatMacDarkLaf.setup();
            } else {
                FlatMacLightLaf.setup();
            }
        } else {
            if (darkTheme) {
                FlatDarkLaf.setup();
            } else {
                FlatLightLaf.setup();
            }
        }
    }

    /** Attempts to install the application Dock/taskbar icon via {@code java.awt.Taskbar} or legacy macOS APIs. */
    public static boolean installDockIcon(Image icon) {
        if (icon == null || GraphicsEnvironment.isHeadless()) {
            return false;
        }
        if (installViaTaskbar(icon)) {
            return true;
        }
        return installViaLegacyMacApplication(icon);
    }

    private static boolean installViaTaskbar(Image icon) {
        try {
            Class<?> taskbarClass = Class.forName("java.awt.Taskbar");
            Method isSupportedMethod = taskbarClass.getMethod("isTaskbarSupported");
            Object supported = isSupportedMethod.invoke(null);
            if (!Boolean.TRUE.equals(supported)) {
                return false;
            }
            Method getTaskbarMethod = taskbarClass.getMethod("getTaskbar");
            Object taskbar = getTaskbarMethod.invoke(null);
            if (taskbar == null) {
                return false;
            }
            Class<?> featureClass = Class.forName("java.awt.Taskbar$Feature");
            Object iconImageFeature = resolveEnumConstant(featureClass, "ICON_IMAGE");
            if (iconImageFeature != null) {
                Method isFeatureSupported = taskbarClass.getMethod("isSupported", featureClass);
                Object featureSupported = isFeatureSupported.invoke(taskbar, iconImageFeature);
                if (!Boolean.TRUE.equals(featureSupported)) {
                    return false;
                }
            }
            Method setIconImageMethod = taskbarClass.getMethod("setIconImage", Image.class);
            setIconImageMethod.invoke(taskbar, icon);
            return true;
        } catch (ReflectiveOperationException | UnsupportedOperationException
                 | SecurityException | LinkageError ex) {
            return false;
        }
    }

    private static boolean installViaLegacyMacApplication(Image icon) {
        try {
            Class<?> appClass = Class.forName("com.apple.eawt.Application");
            Method getAppMethod = appClass.getMethod("getApplication");
            Object app = getAppMethod.invoke(null);
            if (app == null) {
                return false;
            }
            Method setDockIconMethod = appClass.getMethod("setDockIconImage", Image.class);
            setDockIconMethod.invoke(app, icon);
            return true;
        } catch (ReflectiveOperationException | UnsupportedOperationException
                 | SecurityException | LinkageError ex) {
            return false;
        }
    }

    private static Object resolveEnumConstant(Class<?> enumClass, String name) {
        Object[] constants = enumClass.getEnumConstants();
        if (constants == null) {
            return null;
        }
        for (Object constant : constants) {
            if (constant instanceof Enum && ((Enum<?>) constant).name().equals(name)) {
                return constant;
            }
        }
        return null;
    }

    /** Registers a native desktop quit handler invoking {@code onQuitRequest} on the EDT. */
    public static boolean registerQuitHandler(final BooleanSupplier onQuitRequest) {
        if (onQuitRequest == null || GraphicsEnvironment.isHeadless()) {
            return false;
        }
        try {
            if (!Desktop.isDesktopSupported()) {
                return false;
            }
            Desktop desktop = Desktop.getDesktop();
            final Class<?> quitHandlerClass = Class.forName("java.awt.desktop.QuitHandler");
            Method setQuitHandlerMethod = desktop.getClass().getMethod("setQuitHandler", quitHandlerClass);
            Object proxy = Proxy.newProxyInstance(
                    StudioPlatformSupport.class.getClassLoader(),
                    new Class<?>[]{quitHandlerClass},
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxyObj, Method method, Object[] args) {
                            if (method.getDeclaringClass() == Object.class) {
                                return handleObjectMethod(proxyObj, method, args);
                            }
                            if ("handleQuitRequestWith".equals(method.getName())
                                    && args != null && args.length == 2 && args[1] != null) {
                                handleQuitRequest(onQuitRequest, args[1]);
                            }
                            return null;
                        }
                    });
            setQuitHandlerMethod.invoke(desktop, proxy);
            return true;
        } catch (ReflectiveOperationException | UnsupportedOperationException
                 | SecurityException | LinkageError ex) {
            return false;
        }
    }

    private static void handleQuitRequest(final BooleanSupplier onQuitRequest, Object quitResponse) {
        boolean allowQuit = invokeQuitCallbackOnEdt(onQuitRequest);
        String responseMethodName;
        if (allowQuit) {
            responseMethodName = "performQuit";
        } else {
            responseMethodName = "cancelQuit";
        }
        try {
            Method responseMethod = quitResponse.getClass().getMethod(responseMethodName);
            responseMethod.invoke(quitResponse);
        } catch (ReflectiveOperationException | UnsupportedOperationException | SecurityException ex) {
            // Ignore response invocation errors during shutdown.
        }
    }

    private static boolean invokeQuitCallbackOnEdt(final BooleanSupplier onQuitRequest) {
        if (SwingUtilities.isEventDispatchThread()) {
            return onQuitRequest.getAsBoolean();
        }
        final boolean[] result = new boolean[]{false};
        try {
            SwingUtilities.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    result[0] = onQuitRequest.getAsBoolean();
                }
            });
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (InvocationTargetException ex) {
            return false;
        }
        return result[0];
    }

    /** Registers a native desktop About menu handler invoking {@code onAboutRequest}. */
    public static boolean registerAboutHandler(final Runnable onAboutRequest) {
        if (onAboutRequest == null || GraphicsEnvironment.isHeadless()) {
            return false;
        }
        try {
            if (!Desktop.isDesktopSupported()) {
                return false;
            }
            Desktop desktop = Desktop.getDesktop();
            Class<?> aboutHandlerClass = Class.forName("java.awt.desktop.AboutHandler");
            Method setAboutHandlerMethod = desktop.getClass().getMethod("setAboutHandler", aboutHandlerClass);
            Object proxy = Proxy.newProxyInstance(
                    StudioPlatformSupport.class.getClassLoader(),
                    new Class<?>[]{aboutHandlerClass},
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxyObj, Method method, Object[] args) {
                            if (method.getDeclaringClass() == Object.class) {
                                return handleObjectMethod(proxyObj, method, args);
                            }
                            if ("handleAbout".equals(method.getName())) {
                                SwingUtilities.invokeLater(onAboutRequest);
                            }
                            return null;
                        }
                    });
            setAboutHandlerMethod.invoke(desktop, proxy);
            return true;
        } catch (ReflectiveOperationException | UnsupportedOperationException
                 | SecurityException | LinkageError ex) {
            return false;
        }
    }

    private static Object handleObjectMethod(Object proxyObj, Method method, Object[] args) {
        String name = method.getName();
        if ("equals".equals(name)) {
            if (args != null && args.length == 1) {
                return Boolean.valueOf(proxyObj == args[0]);
            }
            return Boolean.FALSE;
        }
        if ("hashCode".equals(name)) {
            return Integer.valueOf(System.identityHashCode(proxyObj));
        }
        if ("toString".equals(name)) {
            return proxyObj.getClass().getName() + "@" + Integer.toHexString(System.identityHashCode(proxyObj));
        }
        return null;
    }

    /** Returns the platform menu shortcut extended modifier mask (compatible with JDK 8 and 9+). */
    public static int getMenuShortcutKeyMaskEx() {
        if (GraphicsEnvironment.isHeadless()) {
            return InputEvent.CTRL_DOWN_MASK;
        }
        try {
            @SuppressWarnings("deprecation")
            int legacyMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMask();
            return toExtendedModifierMask(legacyMask);
        } catch (UnsupportedOperationException | SecurityException ex) {
            return InputEvent.CTRL_DOWN_MASK;
        }
    }

    @SuppressWarnings("deprecation")
    static int toExtendedModifierMask(int legacyMask) {
        if ((legacyMask & Event.META_MASK) != 0) {
            return InputEvent.META_DOWN_MASK;
        }
        if ((legacyMask & Event.CTRL_MASK) != 0) {
            return InputEvent.CTRL_DOWN_MASK;
        }
        if ((legacyMask & InputEvent.META_DOWN_MASK) != 0) {
            return InputEvent.META_DOWN_MASK;
        }
        if ((legacyMask & InputEvent.CTRL_DOWN_MASK) != 0) {
            return InputEvent.CTRL_DOWN_MASK;
        }
        return InputEvent.CTRL_DOWN_MASK;
    }
}
