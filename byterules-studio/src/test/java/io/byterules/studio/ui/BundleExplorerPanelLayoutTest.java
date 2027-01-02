package io.byterules.studio.ui;

import io.byterules.studio.bundles.BundleExplorerService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.ListCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BundleExplorerPanelLayoutTest {

    @Test
    void rootPathsComboExpandsWithPanelWidthAndProvidesFullPathTooltips(@TempDir Path tempDir) throws Exception {
        Path longBundleRoot = tempDir
                .resolve("workspace")
                .resolve("byterules-example-organization")
                .resolve("production-security-policy-bundles");
        Files.createDirectories(longBundleRoot);
        String expectedPath = longBundleRoot.toAbsolutePath().normalize().toString();
        assertTrue(expectedPath.length() > 60, "Expected test path longer than 60 chars: " + expectedPath);

        BundleExplorerPanel panel = new BundleExplorerPanel(
                new BundleExplorerService(),
                Collections.singletonList(longBundleRoot),
                false);
        JPanel controlBar = findNorthControlBar(panel);
        JComboBox<Path> rootPathsCombo = findChildOfType(controlBar, JComboBox.class);
        JButton removeDirButton = findChildOfType(controlBar, JButton.class);
        JCheckBox testModeCheckbox = findChildOfType(controlBar, JCheckBox.class);

        assertNotNull(rootPathsCombo, "Expected rootPathsCombo inside NORTH control bar");
        assertNotNull(removeDirButton, "Expected removeDirButton inside NORTH control bar");
        assertNotNull(testModeCheckbox, "Expected testModeCheckbox inside NORTH control bar");

        layoutPanel(panel, controlBar, 1200, 700);
        assertTrue(rootPathsCombo.getWidth() > 600,
                "Expected rootPathsCombo to expand past prototype width, actual=" + rootPathsCombo.getWidth());
        assertTrue(removeDirButton.getX() + removeDirButton.getWidth() <= controlBar.getWidth(),
                "Expected removeDirButton to remain within control bar bounds");
        assertTrue(testModeCheckbox.getX() + testModeCheckbox.getWidth() <= controlBar.getWidth(),
                "Expected testModeCheckbox to remain within control bar bounds");

        layoutPanel(panel, controlBar, 980, 700);
        int narrowWidth = rootPathsCombo.getWidth();
        layoutPanel(panel, controlBar, 1400, 700);
        int wideWidth = rootPathsCombo.getWidth();
        assertTrue(wideWidth > narrowWidth,
                "Expected rootPathsCombo width to grow on resize (narrow=" + narrowWidth + ", wide=" + wideWidth + ")");

        assertEquals(expectedPath, rootPathsCombo.getToolTipText());

        ListCellRenderer<? super Path> renderer = rootPathsCombo.getRenderer();
        JList<Path> list = new JList<Path>(new Path[] { longBundleRoot });
        Component itemComp = renderer.getListCellRendererComponent(list, longBundleRoot, 0, false, false);
        assertTrue(itemComp instanceof JComponent, "Expected renderer component to be a JComponent");
        assertEquals(expectedPath, ((JComponent) itemComp).getToolTipText());

        Component nullComp = renderer.getListCellRendererComponent(list, null, 0, false, false);
        assertTrue(nullComp instanceof JComponent, "Expected renderer component for null item to be a JComponent");
        assertNull(((JComponent) nullComp).getToolTipText());
    }

    @Test
    void emptyRootPathsComboClearsTooltip() {
        BundleExplorerPanel panel = new BundleExplorerPanel(
                new BundleExplorerService(),
                Collections.<Path>emptyList(),
                false);
        JPanel controlBar = findNorthControlBar(panel);
        JComboBox<Path> rootPathsCombo = findChildOfType(controlBar, JComboBox.class);
        assertNotNull(rootPathsCombo, "Expected rootPathsCombo inside NORTH control bar");
        assertNull(rootPathsCombo.getToolTipText());
    }

    @Test
    void treePopupMenuWiresNewBundleListener() {
        BundleExplorerPanel panel = new BundleExplorerPanel(Collections.emptyList(), false);

        JPopupMenu disabledPopup = panel.buildTreePopupMenu();
        JMenuItem disabledItem = findMenuItem(disabledPopup, "New Bundle...");
        assertNotNull(disabledItem);
        assertFalse(disabledItem.isEnabled());

        AtomicInteger calls = new AtomicInteger(0);
        panel.setNewBundleListener(calls::incrementAndGet);

        JPopupMenu enabledPopup = panel.buildTreePopupMenu();
        JMenuItem enabledItem = findMenuItem(enabledPopup, "New Bundle...");
        assertNotNull(enabledItem);
        assertTrue(enabledItem.isEnabled());

        enabledItem.doClick();
        assertEquals(1, calls.get());
    }

    private static JMenuItem findMenuItem(JPopupMenu popup, String text) {
        for (Component comp : popup.getComponents()) {
            if (comp instanceof JMenuItem) {
                JMenuItem item = (JMenuItem) comp;
                if (text.equals(item.getText())) {
                    return item;
                }
            }
        }
        return null;
    }

    private static JPanel findNorthControlBar(BundleExplorerPanel panel) {
        BorderLayout layout = (BorderLayout) panel.getLayout();
        Component north = layout.getLayoutComponent(BorderLayout.NORTH);
        assertTrue(north instanceof JPanel, "Expected NORTH component to be a JPanel");
        return (JPanel) north;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Component> T findChildOfType(JPanel container, Class<T> type) {
        for (Component child : container.getComponents()) {
            if (type.isInstance(child)) {
                return (T) child;
            }
        }
        return null;
    }

    private static void layoutPanel(BundleExplorerPanel panel, JPanel controlBar, int width, int height) {
        panel.setSize(width, height);
        panel.doLayout();
        controlBar.doLayout();
    }
}
