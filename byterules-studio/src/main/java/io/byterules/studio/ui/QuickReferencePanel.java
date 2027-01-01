package io.byterules.studio.ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.DefaultCaret;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Toggleable Quick Reference / Cheatsheet side panel with click-to-insert snippets
 * for bundle.toml, JEXL context variables, and built-in helper namespaces.
 */
public final class QuickReferencePanel extends JPanel {

    private final Consumer<String> snippetConsumer;
    private final List<JTextArea> descriptionAreas = new ArrayList<>();
    private final List<JTextArea> snippetAreas = new ArrayList<>();
    private final List<JPanel> entryCards = new ArrayList<>();
    private final JTextArea subtitleArea;

    /**
     * Creates the snippet quick-reference panel.
     *
     * @param snippetConsumer callback invoked when the user clicks to insert a snippet
     */
    public QuickReferencePanel(Consumer<String> snippetConsumer) {
        this.snippetConsumer = snippetConsumer;
        setLayout(new BorderLayout(4, 4));
        setPreferredSize(new Dimension(360, 400));
        setMinimumSize(new Dimension(260, 200));
        setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        JPanel header = new JPanel(new BorderLayout(0, 2));
        JLabel title = new JLabel("ByteRules Quick Reference");
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 0.5f));
        subtitleArea = WrappingTextArea.createHintTextArea("Click Insert to paste a snippet at the editor caret.");
        header.add(title, BorderLayout.NORTH);
        header.add(subtitleArea, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("bundle.toml", buildScrollableList(createBundleEntries()));
        tabs.addTab("JEXL Context", buildScrollableList(createJexlContextEntries()));
        tabs.addTab("Helpers", buildScrollableList(createHelperEntries()));
        add(tabs, BorderLayout.CENTER);

        applyTheme(false);
    }

    private JScrollPane buildScrollableList(List<RefEntry> entries) {
        ScrollableListPanel listPanel = new ScrollableListPanel();
        listPanel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        int row = 0;
        for (int i = 0; i < entries.size(); i++) {
            final RefEntry entry = entries.get(i);
            JPanel card = new JPanel(new BorderLayout(4, 3));
            card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(StudioThemeColors.resolveComponentBorderColor(), 1),
                    BorderFactory.createEmptyBorder(6, 8, 6, 8)));

            JPanel topRow = new JPanel(new BorderLayout(4, 0));
            topRow.setOpaque(false);
            JLabel label = new JLabel(entry.label);
            label.setFont(label.getFont().deriveFont(Font.BOLD));
            topRow.add(label, BorderLayout.CENTER);

            JButton insertButton = new JButton("Insert");
            insertButton.setMargin(new Insets(1, 6, 1, 6));
            insertButton.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    if (snippetConsumer != null) {
                        snippetConsumer.accept(entry.snippet);
                    }
                }
            });
            topRow.add(insertButton, BorderLayout.EAST);

            JTextArea desc = WrappingTextArea.createHintTextArea(entry.description);
            descriptionAreas.add(desc);

            JTextArea code = WrappingTextArea.createCodeTextArea(entry.snippet);
            snippetAreas.add(code);

            JPanel headerStack = new JPanel(new BorderLayout(0, 2));
            headerStack.setOpaque(false);
            headerStack.add(topRow, BorderLayout.NORTH);
            headerStack.add(desc, BorderLayout.SOUTH);

            card.add(headerStack, BorderLayout.NORTH);
            card.add(code, BorderLayout.CENTER);
            entryCards.add(card);

            int bottomGap;
            if (i < entries.size() - 1) {
                bottomGap = 6;
            } else {
                bottomGap = 0;
            }
            GridBagConstraints gbc = new GridBagConstraints();
            gbc.gridx = 0;
            gbc.gridy = row;
            gbc.weightx = 1.0;
            gbc.weighty = 0.0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            gbc.anchor = GridBagConstraints.NORTHWEST;
            gbc.insets = new Insets(0, 0, bottomGap, 0);
            listPanel.add(card, gbc);
            row++;
        }

        JPanel filler = new JPanel();
        filler.setOpaque(false);
        GridBagConstraints fillerGbc = new GridBagConstraints();
        fillerGbc.gridx = 0;
        fillerGbc.gridy = row;
        fillerGbc.weightx = 1.0;
        fillerGbc.weighty = 1.0;
        fillerGbc.fill = GridBagConstraints.BOTH;
        listPanel.add(filler, fillerGbc);

        JScrollPane scroll = new JScrollPane(listPanel);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return scroll;
    }

    /** Updates snippet code-block styling for the active light or dark theme. */
    public void applyTheme(boolean darkTheme) {
        Color border = StudioThemeColors.resolveComponentBorderColor();
        Color muted = DialogFormHelper.resolveMutedForeground();
        Color codeBg;
        Color codeFg;
        if (darkTheme) {
            codeBg = new Color(43, 45, 48);
            codeFg = new Color(212, 212, 212);
        } else {
            codeBg = new Color(245, 246, 248);
            codeFg = new Color(36, 41, 46);
        }
        subtitleArea.setForeground(muted);
        for (JTextArea area : descriptionAreas) {
            area.setForeground(muted);
        }
        for (JTextArea area : snippetAreas) {
            area.setBackground(codeBg);
            area.setForeground(codeFg);
        }
        for (JPanel card : entryCards) {
            card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(border, 1),
                    BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        }
        repaint();
    }

    private static final class WrappingTextArea extends JTextArea {

        private WrappingTextArea(String text) {
            super(text);
            setEditable(false);
            setLineWrap(true);
            setWrapStyleWord(true);
            setCaretPosition(0);
            if (getCaret() instanceof DefaultCaret) {
                ((DefaultCaret) getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
            }
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, super.getMinimumSize().height);
        }

        private static JTextArea createHintTextArea(String text) {
            WrappingTextArea area = new WrappingTextArea(text);
            area.setFocusable(false);
            area.setOpaque(false);
            area.setBorder(BorderFactory.createEmptyBorder());
            area.setForeground(DialogFormHelper.resolveMutedForeground());
            Font base = area.getFont();
            if (base != null) {
                area.setFont(base.deriveFont(Math.max(10.0f, base.getSize2D() - 1.5f)));
            }
            return area;
        }

        private static JTextArea createCodeTextArea(String snippet) {
            WrappingTextArea area = new WrappingTextArea(snippet);
            area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
            area.setBorder(BorderFactory.createEmptyBorder(3, 4, 3, 4));
            return area;
        }
    }

    private static final class ScrollableListPanel extends JPanel implements Scrollable {

        private int lastLaidOutWidth = -1;

        private ScrollableListPanel() {
            super(new GridBagLayout());
        }

        @Override
        public void setBounds(int x, int y, int width, int height) {
            super.setBounds(x, y, width, height);
            if (width > 0 && width != lastLaidOutWidth) {
                lastLaidOutWidth = width;
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        revalidate();
                    }
                });
            }
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            if (orientation == SwingConstants.VERTICAL) {
                return Math.max(32, visibleRect.height - 24);
            }
            return 16;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    static List<String> bundleTomlSnippets() {
        List<String> snippets = new ArrayList<>();
        for (RefEntry entry : createBundleEntries()) {
            snippets.add(entry.snippet);
        }
        return snippets;
    }

    static List<String> helperSnippets() {
        List<String> snippets = new ArrayList<>();
        for (RefEntry entry : createHelperEntries()) {
            snippets.add(entry.snippet);
        }
        return snippets;
    }
    private static List<RefEntry> createBundleEntries() {
        List<RefEntry> list = new ArrayList<>();
        list.add(new RefEntry(
                "[bundle] header",
                "Bundle identity, display title, version, and defaults.",
                "[bundle]\n"
                        + "id = \"com.acme.security\"\n"
                        + "name = \"Acme Security Guards\"\n"
                        + "version = \"1.0.0\"\n"
                        + "enabled = true\n"
                        + "default_mode = \"SECURITY\"\n"
                        + "default_action = \"BLOCK\""));
        list.add(new RefEntry(
                "[[rules]] exact class",
                "Match exact class name(s) and method(s).",
                "[[rules]]\n"
                        + "id = \"block-shell-exec\"\n"
                        + "when = \"ENTRY\"\n"
                        + "mode = \"SECURITY\"\n"
                        + "action = \"BLOCK\"\n"
                        + "message = \"Blocked shell execution\"\n"
                        + "classes = [\"java.lang.ProcessBuilder\"]\n"
                        + "methods = [\"start\"]\n"
                        + "expr = \"proc.command(self, args).size() > 0 && proc.isShell(proc.command(self, args)[0])\""));
        list.add(new RefEntry(
                "[[rules]] supertype + params",
                "Match subtypes and specific overload signature.",
                "[[rules]]\n"
                        + "id = \"audit-sql-write\"\n"
                        + "when = \"ENTRY\"\n"
                        + "action = \"AUDIT\"\n"
                        + "supertype = \"java.sql.Statement\"\n"
                        + "methods = [\"executeQuery\", \"executeUpdate\"]\n"
                        + "params = [\"java.lang.String\"]\n"
                        + "expr = \"sql.hasInjectionPattern(arg0)\""));
        list.add(new RefEntry(
                "[[rules]] classes + params + script",
                "Match exact classes and exact erased params using an external .jexl script.",
                "[[rules]]\n"
                        + "id = \"check-service\"\n"
                        + "when = \"EXIT\"\n"
                        + "action = \"AUDIT\"\n"
                        + "classes = [\"com.acme.OrderService\", \"com.acme.BillingService\"]\n"
                        + "methods = [\"handle\"]\n"
                        + "params = [\"java.lang.String\", \"int\"]\n"
                        + "script = \"scripts/check-service.jexl\""));
        list.add(new RefEntry(
                "[[rules]] Java handler",
                "Reference a Janino-compiled RuleHandler class.",
                "[[rules]]\n"
                        + "id = \"redact-pii\"\n"
                        + "when = \"EXIT\"\n"
                        + "action = \"INJECT\"\n"
                        + "classes = [\"com.acme.CustomerService\"]\n"
                        + "methods = [\"getCustomerProfile\"]\n"
                        + "handler = \"handlers/RedactPiiHandler.java\""));
        return list;
    }

    private static List<RefEntry> createJexlContextEntries() {
        List<RefEntry> list = new ArrayList<>();
        list.add(new RefEntry("ctx", "InvocationContext instance (audit, enforce, setReturnValue).", "ctx"));
        list.add(new RefEntry("args / arg0..arg3", "Method argument array and fast positional aliases.", "arg0"));
        list.add(new RefEntry("argCount", "Number of arguments passed to the target call.", "argCount > 0"));
        list.add(new RefEntry("self", "Target receiver object (null for static methods).", "self"));
        list.add(new RefEntry("returnValue", "Method return value during EXIT phase.", "returnValue"));
        list.add(new RefEntry("thrown", "Throwable thrown by target method on EXIT.", "thrown != null"));
        list.add(new RefEntry("signature", "Formatted target method signature string.", "signature"));
        list.add(new RefEntry("user", "Current principal from RuleContext.", "user"));
        list.add(new RefEntry("ruleContext", "Per-invocation / scoped RuleContext map.", "ruleContext.get('key')"));
        list.add(new RefEntry("globalContext", "Shared process-wide GlobalContext store.", "globalContext.get('key')"));
        list.add(new RefEntry("rule", "Active RuleMetadata (bundleId, ruleId, action).", "rule.qualifiedId"));
        return list;
    }

    private static List<RefEntry> createHelperEntries() {
        List<RefEntry> list = new ArrayList<>();
        list.add(new RefEntry(
                "http (HttpHelpers)",
                "method, uri, header, queryParam, clientIp, urlDecode.",
                "http.header(arg0, 'X-Forwarded-For')"));
        list.add(new RefEntry(
                "sql (JdbcHelpers)",
                "extractSql, isWriteQuery, hasInjectionPattern, isPrepared, schema, catalog.",
                "sql.hasInjectionPattern(sql.extractSql(self, args))"));
        list.add(new RefEntry(
                "net (NetHelpers)",
                "host, port, isLoopbackOrPrivate, isCloudMetadataIp, isScheme.",
                "net.isCloudMetadataIp(net.host(arg0))"));
        list.add(new RefEntry(
                "pii (PiiHelpers)",
                "maskEmail, maskSsn, maskCreditCard, redactMap.",
                "pii.redactMap(returnValue, 'ssn', 'email')"));
        list.add(new RefEntry(
                "proc (ProcessHelpers)",
                "command, executableName, isShell.",
                "proc.command(self, args).size() > 0 && proc.isShell(proc.command(self, args)[0])"));
        list.add(new RefEntry(
                "text (TextHelpers)",
                "isBlank, containsIgnoreCase, containsAnyIgnoreCase, startsWithAnyIgnoreCase, endsWithAnyIgnoreCase, matches.",
                "text.containsAnyIgnoreCase(arg0, 'drop table', 'delete from')"));
        return list;
    }

    private static final class RefEntry {
        private final String label;
        private final String description;
        private final String snippet;

        private RefEntry(String label, String description, String snippet) {
            this.label = label;
            this.description = description;
            this.snippet = snippet;
        }
    }
}
