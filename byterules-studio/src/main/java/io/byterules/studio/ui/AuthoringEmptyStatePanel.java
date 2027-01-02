package io.byterules.studio.ui;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.function.Supplier;

/**
 * Welcome / empty-state panel shown in {@link RuleAuthoringPanel} when no editor tabs are open.
 */
final class AuthoringEmptyStatePanel extends JPanel {

    AuthoringEmptyStatePanel(
            final Supplier<Runnable> openDirectoryCallbackSupplier,
            final Supplier<Runnable> newBundleCallbackSupplier,
            final Supplier<Runnable> newRuleCallbackSupplier) {
        super(new GridBagLayout());

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));

        JLabel title = new JLabel("No files open in Rule Authoring");
        title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD, title.getFont().getSize2D() + 3.0f));
        title.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel subtitle = DialogFormHelper.createHintLabel(
                "Double-click a bundle or rule in Bundle Explorer, or use a quick action below.");
        subtitle.setAlignmentX(Component.CENTER_ALIGNMENT);

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 10));
        buttonRow.setOpaque(false);

        JButton openDirBtn = new JButton("Open Bundle Directory");
        openDirBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                invokeCallback(openDirectoryCallbackSupplier);
            }
        });
        JButton newBundleBtn = new JButton("New Bundle...");
        newBundleBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                invokeCallback(newBundleCallbackSupplier);
            }
        });
        JButton newRuleBtn = new JButton("New Rule...");
        newRuleBtn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                invokeCallback(newRuleCallbackSupplier);
            }
        });

        buttonRow.add(openDirBtn);
        buttonRow.add(newBundleBtn);
        buttonRow.add(newRuleBtn);

        content.add(title);
        content.add(Box.createVerticalStrut(6));
        content.add(subtitle);
        content.add(Box.createVerticalStrut(8));
        content.add(buttonRow);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(12, 12, 12, 12);
        add(content, gbc);
    }

    private static void invokeCallback(Supplier<Runnable> supplier) {
        if (supplier == null) {
            return;
        }
        Runnable callback = supplier.get();
        if (callback != null) {
            callback.run();
        }
    }
}
