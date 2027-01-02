package io.byterules.studio.ui;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.Insets;

/**
 * Shared layout helper for two-column GridBagLayout form dialogs in ByteRules Studio.
 */
final class DialogFormHelper {

    private static final Color DEFAULT_MUTED_COLOR = new Color(120, 120, 120);

    private DialogFormHelper() {
    }

    static void addRow(
            JPanel panel,
            GridBagConstraints gbc,
            int row,
            String labelText,
            Component component) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(new JLabel(labelText), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        panel.add(component, gbc);
    }

    static int addRowWithHelp(
            JPanel panel,
            GridBagConstraints gbc,
            int row,
            String labelText,
            Component component,
            String inlineHint,
            String htmlTooltip) {
        Insets originalInsets = gbc.insets;
        int bottomForControl = originalInsets.bottom;
        if (inlineHint != null && !inlineHint.trim().isEmpty()) {
            bottomForControl = 1;
        }
        gbc.insets = new Insets(originalInsets.top, originalInsets.left, bottomForControl, originalInsets.right);
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        JLabel label = new JLabel(labelText);
        if (htmlTooltip != null && !htmlTooltip.trim().isEmpty()) {
            JPanel labelContainer = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            labelContainer.setOpaque(false);
            labelContainer.add(label);
            labelContainer.add(createInfoBadge(htmlTooltip));
            panel.add(labelContainer, gbc);
        } else {
            panel.add(label, gbc);
        }

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        panel.add(component, gbc);

        int nextRow = row + 1;
        if (inlineHint != null && !inlineHint.trim().isEmpty()) {
            gbc.insets = new Insets(0, originalInsets.left + 1, originalInsets.bottom + 2, originalInsets.right);
            gbc.gridx = 1;
            gbc.gridy = nextRow;
            gbc.weightx = 1.0;
            gbc.gridwidth = 1;
            panel.add(createHintLabel(inlineHint), gbc);
            nextRow++;
        }
        gbc.insets = originalInsets;
        return nextRow;
    }

    static void setPlaceholder(JTextComponent component, String placeholder) {
        if (component == null) {
            return;
        }
        component.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, placeholder);
    }

    static void setClearButtonEnabled(JTextField field, boolean enabled) {
        if (field == null) {
            return;
        }
        field.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, Boolean.valueOf(enabled));
    }

    static JLabel createHintLabel(String text) {
        JLabel hint = new JLabel(text);
        hint.setForeground(resolveMutedForeground());
        Font base = hint.getFont();
        if (base != null) {
            float smaller = Math.max(10.0f, base.getSize2D() - 1.5f);
            hint.setFont(base.deriveFont(smaller));
        }
        return hint;
    }

    static DocumentListener onTextChanged(final Runnable callback) {
        return new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                if (callback != null) {
                    callback.run();
                }
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                if (callback != null) {
                    callback.run();
                }
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                if (callback != null) {
                    callback.run();
                }
            }
        };
    }

    private static JLabel createInfoBadge(String htmlTooltip) {
        JLabel badge = new JLabel("?");
        Color muted = resolveMutedForeground();
        badge.setForeground(muted);
        badge.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(muted, 1, true),
                BorderFactory.createEmptyBorder(0, 4, 0, 4)));
        Font base = badge.getFont();
        if (base != null) {
            float smaller = Math.max(9.5f, base.getSize2D() - 2.0f);
            badge.setFont(base.deriveFont(Font.BOLD, smaller));
        }
        badge.setToolTipText(htmlTooltip);
        return badge;
    }

    static Color resolveMutedForeground() {
        Color muted = UIManager.getColor("Label.disabledForeground");
        if (muted == null) {
            muted = DEFAULT_MUTED_COLOR;
        }
        return muted;
    }

    static String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '&') {
                sb.append("&amp;");
            } else if (ch == '<') {
                sb.append("&lt;");
            } else if (ch == '>') {
                sb.append("&gt;");
            } else if (ch == '"') {
                sb.append("&quot;");
            } else if (ch == '\'') {
                sb.append("&#39;");
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    static String toHexColor(Color color, String fallbackHex) {
        if (color == null) {
            return fallbackHex;
        }
        return String.format("#%02x%02x%02x",
                Integer.valueOf(color.getRed()),
                Integer.valueOf(color.getGreen()),
                Integer.valueOf(color.getBlue()));
    }
}
