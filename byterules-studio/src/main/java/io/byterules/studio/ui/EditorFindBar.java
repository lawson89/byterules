package io.byterules.studio.ui;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rtextarea.SearchContext;
import org.fife.ui.rtextarea.SearchEngine;
import org.fife.ui.rtextarea.SearchResult;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.util.function.Supplier;

/**
 * Inline search bar component for {@link RuleAuthoringPanel}.
 */
final class EditorFindBar extends JPanel {

    private final Supplier<RSyntaxTextArea> activeTextAreaSupplier;
    private final JTextField findField = new JTextField(22);
    private final JCheckBox matchCaseCheck = new JCheckBox("Match case", false);
    private final JLabel statusLabel = new JLabel("");

    EditorFindBar(Supplier<RSyntaxTextArea> activeTextAreaSupplier) {
        super(new FlowLayout(FlowLayout.LEFT, 6, 4));
        this.activeTextAreaSupplier = activeTextAreaSupplier;

        setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        setVisible(false);

        add(new JLabel("Find:"));
        DialogFormHelper.setPlaceholder(findField, "Search active file...");
        DialogFormHelper.setClearButtonEnabled(findField, true);
        add(findField);

        JButton nextButton = new JButton("Next");
        nextButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                performFind(true);
            }
        });
        JButton prevButton = new JButton("Previous");
        prevButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                performFind(false);
            }
        });
        JButton closeFindButton = new JButton("Close");
        closeFindButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                hideBar();
            }
        });

        add(nextButton);
        add(prevButton);
        add(matchCaseCheck);
        add(closeFindButton);
        add(statusLabel);

        findField.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                performFind(true);
            }
        });
        findField.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "hideFindBar");
        findField.getActionMap().put("hideFindBar", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                hideBar();
            }
        });
    }

    void showBar() {
        setVisible(true);
        findField.requestFocusInWindow();
        findField.selectAll();
    }

    void hideBar() {
        setVisible(false);
        statusLabel.setText("");
        RSyntaxTextArea active = activeTextAreaSupplier.get();
        if (active != null) {
            active.requestFocusInWindow();
        }
    }

    void performFind(boolean forward) {
        RSyntaxTextArea active = activeTextAreaSupplier.get();
        if (active == null) {
            return;
        }
        String query = findField.getText();
        if (query == null || query.isEmpty()) {
            statusLabel.setText("");
            return;
        }
        SearchContext context = new SearchContext();
        context.setSearchFor(query);
        context.setMatchCase(matchCaseCheck.isSelected());
        context.setSearchForward(forward);
        context.setSearchWrap(true);
        SearchResult result = SearchEngine.find(active, context);
        if (result.wasFound()) {
            statusLabel.setText("");
        } else {
            statusLabel.setText("Not found");
        }
    }
}
