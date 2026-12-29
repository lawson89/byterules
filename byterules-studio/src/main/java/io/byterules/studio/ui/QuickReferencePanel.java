package io.byterules.studio.ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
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
    private final List<JLabel> descriptionLabels = new ArrayList<>();
    private final List<JTextArea> snippetAreas = new ArrayList<>();
    private final List<JPanel> entryCards = new ArrayList<>();
    private final JLabel subtitleLabel;

    public QuickReferencePanel(Consumer<String> snippetConsumer) {
        this.snippetConsumer = snippetConsumer;
        setLayout(new BorderLayout(4, 4));
        setPreferredSize(new Dimension(340, 400));
        setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        JPanel header = new JPanel(new BorderLayout(0, 2));
        JLabel title = new JLabel("ByteRules Quick Reference");
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 0.5f));
        subtitleLabel = DialogFormHelper.createHintLabel("Click Insert to paste a snippet at the editor caret.");
        header.add(title, BorderLayout.NORTH);
        header.add(subtitleLabel, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("bundle.toml", buildScrollableList(createBundleEntries()));
        tabs.addTab("JEXL Context", buildScrollableList(createJexlContextEntries()));
        tabs.addTab("Helpers", buildScrollableList(createHelperEntries()));
        add(tabs, BorderLayout.CENTER);

        applyTheme(false);
    }

    private JScrollPane buildScrollableList(List<RefEntry> entries) {
        JPanel listPanel = new JPanel();
        listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS));
        listPanel.setBorder(BorderFactory.createEmptyBorder(6, 4, 6, 4));

        for (final RefEntry entry : entries) {
            JPanel card = new JPanel(new BorderLayout(4, 3));
            card.setAlignmentX(LEFT_ALIGNMENT);
            card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 180));
            card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(resolveBorderColor(), 1),
                    BorderFactory.createEmptyBorder(6, 6, 6, 6)));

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

            JLabel desc = DialogFormHelper.createHintLabel(entry.description);
            descriptionLabels.add(desc);

            JTextArea code = new JTextArea(entry.snippet);
            code.setEditable(false);
            code.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
            code.setLineWrap(true);
            code.setWrapStyleWord(true);
            code.setBorder(BorderFactory.createEmptyBorder(3, 4, 3, 4));
            snippetAreas.add(code);

            JPanel headerStack = new JPanel(new BorderLayout(0, 2));
            headerStack.setOpaque(false);
            headerStack.add(topRow, BorderLayout.NORTH);
            headerStack.add(desc, BorderLayout.SOUTH);

            card.add(headerStack, BorderLayout.NORTH);
            card.add(code, BorderLayout.CENTER);
            entryCards.add(card);

            listPanel.add(card);
            listPanel.add(Box.createVerticalStrut(6));
        }

        listPanel.add(Box.createVerticalGlue());
        JScrollPane scroll = new JScrollPane(listPanel);
        scroll.getVerticalScrollBar().setUnitIncrement(14);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return scroll;
    }

    public void applyTheme(boolean darkTheme) {
        Color border = resolveBorderColor();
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
        subtitleLabel.setForeground(muted);
        for (JLabel label : descriptionLabels) {
            label.setForeground(muted);
        }
        for (JTextArea area : snippetAreas) {
            area.setBackground(codeBg);
            area.setForeground(codeFg);
        }
        for (JPanel card : entryCards) {
            card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(border, 1),
                    BorderFactory.createEmptyBorder(6, 6, 6, 6)));
        }
        repaint();
    }

    private static Color resolveBorderColor() {
        Color border = UIManager.getColor("Component.borderColor");
        if (border == null) {
            border = new Color(185, 185, 185);
        }
        return border;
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
                "[[rules]] class_regex + script",
                "Match classes via regex using an external .jexl script.",
                "[[rules]]\n"
                        + "id = \"check-service\"\n"
                        + "when = \"EXIT\"\n"
                        + "action = \"AUDIT\"\n"
                        + "class_regex = \"com\\\\.acme\\\\..*Service\"\n"
                        + "methods = [\"handle\"]\n"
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
