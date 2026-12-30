package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Text;

import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Control;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.Tab;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;

import java.util.Locale;

/** The text a user sees on controls, menu items, tabs and column headers. All on the JavaFX thread. */
final class FxText {

    /** Where {@code Tooltip.install} keeps the tooltip of a node; the same in every version. */
    private static final String TOOLTIP_KEY = "javafx.scene.control.Tooltip";

    private FxText() {
    }

    /**
     * Text, or "" for null, without surrounding blanks and without icons: those that come from a font are
     * characters of the area for private use, which say nothing to a reader and must not hide a tooltip.
     */
    static String plain(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder kept = null;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            int length = Character.charCount(c);
            if (Character.getType(c) == Character.PRIVATE_USE) {
                kept = kept == null ? new StringBuilder(s.substring(0, i)) : kept;
            } else if (kept != null) {
                kept.appendCodePoint(c);
            }
            i += length;
        }
        return (kept == null ? s : kept.toString()).trim();
    }

    /** Whether a text shows only icons, see {@link #plain}. */
    static boolean isIcon(String s) {
        return s != null && s.trim().length() > 0 && plain(s).length() == 0;
    }

    /**
     * Whether what is typed into element must not be told. Password fields of libraries often extend a plain text
     * field, so what it says it is, and what its classes are called, count as well. Some keep another text field
     * inside, which has the focus.
     */
    static boolean isPassword(Object element) {
        if (element instanceof PasswordField) {
            return true;
        }
        if (!(element instanceof TextInputControl)) {
            return false;
        }
        if (((Node) element).getAccessibleRole() == AccessibleRole.PASSWORD_FIELD) {
            return true;
        }
        for (Class<?> c = element.getClass(); c != TextInputControl.class; c = c.getSuperclass()) {
            if (c.getSimpleName().toLowerCase(Locale.ROOT).contains("password")) {
                return true;
            }
        }
        Node outer = ((Node) element).getParent();
        for (int i = 0; outer != null && i < 3; i++) {
            if (outer instanceof TextInputControl) {
                return isPassword(outer);
            }
            outer = outer.getParent();
        }
        return false;
    }

    /** What is in a text component, unchanged; "" for null. */
    static String exact(TextInputControl input) {
        String text = input.getText();
        return text == null ? "" : text;
    }

    /** As one line, for rows and items. */
    static String oneLine(String s) {
        return s == null ? "" : s.replace('\n', ' ').replace('\r', ' ');
    }

    /** As {@code String.valueOf}, also where the application's toString fails: one value must not hide the rest. */
    static String valueOf(Object value) {
        try {
            return String.valueOf(value);
        } catch (RuntimeException e) {
            return "(cannot be read: " + e.getClass().getSimpleName() + ")";
        }
    }

    /** What the application wrote for a text with a mnemonic, "_Save"; null if that is what is shown. */
    static String raw(Object element) {
        String text = element instanceof Labeled && ((Labeled) element).isMnemonicParsing()
                ? ((Labeled) element).getText() : element instanceof MenuItem && ((MenuItem) element).isMnemonicParsing()
                ? ((MenuItem) element).getText() : null;
        return text == null || text.indexOf('_') < 0 ? null : plain(text);
    }

    /** The text of a button, label or cell, without the mark of its mnemonic; not that of its graphic. */
    static String of(Labeled labeled) {
        String text = labeled.getText();
        return plain(labeled.isMnemonicParsing() ? withoutMnemonic(text) : text);
    }

    /** The text of a menu item; one that shows a node of the application's is read from that node. */
    static String of(MenuItem item) {
        String text = plain(item.isMnemonicParsing() ? withoutMnemonic(item.getText()) : item.getText());
        if (text.length() == 0 && item instanceof CustomMenuItem) {
            Node content = ((CustomMenuItem) item).getContent();
            text = content instanceof ButtonBase ? of((ButtonBase) content) : inside(content);
            if (text.length() == 0 && content != null) {
                text = plain(content.getAccessibleText()); // a slider, say
            }
        }
        return text.length() > 0 ? text : inside(item.getGraphic());
    }

    static String of(Tab tab) {
        String text = plain(tab.getText());
        if (text.length() == 0) {
            text = inside(tab.getGraphic());
        }
        return text.length() > 0 || tab.getTooltip() == null ? text : plain(tab.getTooltip().getText());
    }

    /** The header of a column; one inside another as "Address > Street". */
    static String of(TableColumnBase<?, ?> column) {
        String text = plain(column.getText());
        if (text.length() == 0) {
            text = inside(column.getGraphic());
        }
        TableColumnBase<?, ?> parent = column.getParentColumn();
        String above = parent == null ? "" : of(parent);
        return above.length() == 0 ? text : above + " > " + text;
    }

    /**
     * What JavaFX leaves out of a text when it looks for mnemonics: the first single underscore before a
     * character, or a mnemonic given as _(X); a double underscore stands for one.
     */
    static String withoutMnemonic(String s) {
        if (s == null || s.indexOf('_') < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            char next = i + 1 < s.length() ? s.charAt(i + 1) : ' ';
            if (c != '_' || Character.isWhitespace(next)) {
                sb.append(c);
                i++;
            } else if (next == '_') {
                sb.append('_');
                i += 2;
            } else {
                boolean appended = next == '(' && i + 3 < s.length() && s.charAt(i + 3) == ')';
                return sb.append(s.substring(i + (appended ? 4 : 1))).toString();
            }
        }
        return sb.toString();
    }

    /** A value of a slider or divider, without the noise of computing it: 200, not 199.99998. */
    static String number(double value) {
        double rounded = Math.rint(value * 10000) / 10000;
        return rounded == Math.rint(rounded) && Math.abs(rounded) < 1e15 ? String.valueOf((long) rounded)
                : String.valueOf(rounded);
    }

    /** The tooltip's text, or "". Also of a node that is no control. */
    static String tooltip(Node node) {
        Tooltip tooltip = node instanceof Control ? ((Control) node).getTooltip() : null;
        if (tooltip == null && node.hasProperties()) {
            Object installed = node.getProperties().get(TOOLTIP_KEY);
            tooltip = installed instanceof Tooltip ? (Tooltip) installed : null;
        }
        return tooltip == null ? "" : plain(tooltip.getText());
    }

    /**
     * All text a graphic shows, in order, separated by blanks: labels, buttons, values of fields; a check box
     * as [x] or [ ]. "" if there is none.
     */
    static String inside(Node graphic) {
        StringBuilder sb = new StringBuilder();
        if (graphic != null) {
            collect(graphic, sb, 0);
        }
        return sb.toString();
    }

    private static void collect(Node node, StringBuilder sb, int depth) {
        if (!node.isVisible() || depth > 20) {
            return;
        }
        String text = "";
        if (node instanceof CheckBox) {
            CheckBox box = (CheckBox) node;
            text = (box.isIndeterminate() ? "[-]" : box.isSelected() ? "[x]" : "[ ]") + " " + of(box);
        } else if (node instanceof Labeled) {
            text = of((Labeled) node);
            if (text.length() == 0) {
                text = inside(((Labeled) node).getGraphic());
            }
            if (text.length() == 0 && node instanceof ButtonBase) {
                text = tooltip(node);
            }
        } else if (node instanceof javafx.scene.text.Text) {
            text = ((javafx.scene.text.Text) node).getText();
        } else if (isPassword(node)) {
            text = "";
        } else if (node instanceof TextInputControl) {
            text = ((TextInputControl) node).getText();
        } else if (node instanceof ComboBoxBase || node instanceof ChoiceBox) {
            Object value = node instanceof ComboBoxBase ? ((ComboBoxBase<?>) node).getValue()
                    : ((ChoiceBox<?>) node).getValue();
            text = value == null ? "" : valueOf(value);
        } else if (node instanceof ProgressIndicator) {
            double progress = ((ProgressIndicator) node).getProgress();
            text = progress < 0 ? "" : Math.round(progress * 100) + "%";
        } else {
            for (Node child : FxTree.children(node)) {
                collect(child, sb, depth + 1);
            }
        }
        text = plain(oneLine(text));
        if (text.length() == 0 && !(node instanceof Control)) {
            text = Text.isBlank(node.getAccessibleText()) ? "" : plain(node.getAccessibleText());
        }
        if (text.length() > 0) {
            sb.append(sb.length() > 0 ? " " : "").append(text);
        }
    }
}
