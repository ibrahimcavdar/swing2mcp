package io.github.ibrahimcavdar.swing2mcp.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Which button of a dialog a name means; every toolkit answers its dialogs with these rules. */
public final class DialogButtons {

    /** The window's close box was meant. */
    public static final int CLOSE = -1;
    /** No button matches: see {@link #none}. */
    public static final int NONE = -2;

    private DialogButtons() {
    }

    /**
     * The index in texts: a text the wanted role has in this user interface, then the name ignoring case,
     * then as the start of a text (three letters or more); else {@link #CLOSE} or {@link #NONE}.
     */
    public static int find(List<String> texts, List<String> roleTexts, String wanted) {
        for (String candidate : roleTexts) {
            int at = texts.indexOf(candidate);
            if (at >= 0) {
                return at;
            }
        }
        for (int i = 0; i < texts.size(); i++) {
            if (texts.get(i).equalsIgnoreCase(wanted)) {
                return i;
            }
        }
        for (int i = 0; i < texts.size(); i++) {
            if (wanted.length() > 2 && texts.get(i).toLowerCase(Locale.ROOT).startsWith(wanted.toLowerCase(Locale.ROOT))) {
                return i;
            }
        }
        return wanted.equalsIgnoreCase("close") ? CLOSE : NONE;
    }

    public static IllegalArgumentException none(List<String> texts, String wanted, String dialog) {
        List<String> names = new ArrayList<String>();
        for (String text : texts) {
            if (!text.isEmpty()) {
                names.add(text);
            }
        }
        return new IllegalArgumentException("No button " + Text.quote(wanted) + " in " + dialog + "; buttons: " + names
                + ", or \"close\" for the window's close box");
    }
}
