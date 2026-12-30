package io.github.ibrahimcavdar.swing2mcp.agent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;

/**
 * Finds a component by what the snapshot says about it, for callers that cannot keep a ref from one run
 * of the application to the next (a test that is run again later). Wherever a ref is accepted, a locator
 * is too. It is written like the start of a snapshot line:
 *
 * <pre>
 *   button "Save"                      role and name
 *   label /saved: .+/                  a regular expression found in the name; /save/i ignores case
 *   field=txtName                      the Java field that holds the component
 *   textfield field=txtName            both
 *   dialog "Confirm" &gt; button "OK"     inside something (a window, group, panel, tabs...)
 *   button "..." #2                    the second match, in snapshot order
 * </pre>
 *
 * A locator must match exactly one component. None (yet) is waited for like a component that is not
 * usable yet; several is an error at once, because waiting does not make a locator less ambiguous.
 */
public final class Locators {

    /** The first word of every snapshot line that describes a component. */
    static final List<String> ROLES = Arrays.asList(
            "frame", "dialog", "window", "internalframe", "desktop", "filechooser",
            "menubar", "menu", "menuitem", "checkmenuitem", "radiomenuitem", "popupmenu",
            "toolbar", "group", "panel", "tabs", "splitpane",
            "label", "image", "button", "togglebutton", "checkbox", "radio",
            "textfield", "passwordfield", "textarea", "textpane",
            "combobox", "list", "table", "tree", "spinner", "slider", "progressbar",
            "custom", "canvas");

    /** Roles whose line names the component's class before its text. */
    private static final List<String> CLASS_FIRST = Arrays.asList("custom", "panel", "canvas");
    private static final Pattern REF = Pattern.compile("e\\d+");
    private static final int LISTED = 12;

    /** What can be searched: everything on screen, in snapshot order, items of closed menus too. */
    public interface Source {
        List<Outline.Entry> entries() throws Exception;
    }

    private final RefRegistry refs;
    /** The thread a locator is searched on: the source's UI thread. */
    private final Waiting.UiThread ui;
    private final Source source;

    public Locators(RefRegistry refs, Waiting.UiThread ui, Source source) {
        this.refs = refs;
        this.ui = ui;
        this.source = source;
    }

    static boolean isRef(String target) {
        return REF.matcher(target.trim()).matches();
    }

    /** One part of a locator, between " > ". */
    private static final class Step {
        String role;
        String name;
        /** In place of a name: a regular expression that must be found in the name. */
        Pattern pattern;
        String field;

        boolean matches(Outline.Entry entry) {
            if (role != null && !role.equals(roleOf(entry.line))) {
                return false;
            }
            if (field != null && !field.equals(entry.field)) {
                return false;
            }
            if (pattern != null) {
                String shown = nameOf(entry.line);
                return shown != null && pattern.matcher(shown).find();
            }
            return name == null || sameName(name, nameOf(entry.line)) || name.equals(entry.alias);
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder(role == null ? "" : role);
            if (name != null) {
                sb.append(sb.length() > 0 ? " " : "").append(Text.quote(name));
            }
            if (pattern != null) {
                sb.append(sb.length() > 0 ? " " : "").append('/').append(pattern.pattern()).append('/')
                        .append((pattern.flags() & Pattern.CASE_INSENSITIVE) != 0 ? "i" : "");
            }
            if (field != null) {
                sb.append(sb.length() > 0 ? " " : "").append("field=").append(field);
            }
            return sb.toString();
        }
    }

    /** What a locator found: the component and its part of the snapshot. */
    public static final class Found {
        public final Object element;
        public final String text;

        Found(Object element, String text) {
            this.element = element;
            this.text = text;
        }
    }

    /**
     * The component a ref or locator stands for. Call from a request thread: a locator that matches
     * nothing yet is waited for, up to timeoutMs.
     */
    public Object resolve(final String target, Map<String, String> p) throws Exception {
        if (isRef(target)) {
            return byRef(target);
        }
        return Waiting.whenUsable(ui, p, new StringBuilder(), new Callable<Object>() {
            public Object call() throws Exception {
                return find(target).element;
            }
        });
    }

    /** As {@link #resolve}, but on the UI thread and without waiting: nothing matching is a {@link Waiting.NotReady}. */
    public Object now(String target) throws Exception {
        return isRef(target) ? byRef(target) : find(target).element;
    }

    private Object byRef(String ref) {
        Object element = refs.resolve(ref.trim());
        if (element == null) {
            throw new IllegalArgumentException("Unknown or disposed ref " + ref.trim() + "; take a new snapshot");
        }
        return element;
    }

    /** Must run on the source's UI thread. */
    Found find(String locator) throws Exception {
        List<Step> steps = new ArrayList<Step>();
        int nth = parse(locator, steps);
        List<Outline.Entry> entries = source.entries();
        Step last = steps.get(steps.size() - 1);
        List<Outline.Entry> matches = new ArrayList<Outline.Entry>();
        List<Outline.Entry> sameRole = new ArrayList<Outline.Entry>();
        for (Outline.Entry entry : entries) {
            if (!inside(entry.parent, steps, steps.size() - 2)) {
                continue;
            }
            if (last.matches(entry)) {
                matches.add(entry);
            } else if (last.role != null && last.role.equals(roleOf(entry.line))) {
                sameRole.add(entry);
            }
        }
        String shown = shown(steps);
        if (matches.isEmpty() || nth > matches.size()) {
            throw new Waiting.NotReady(nth > 0 && !matches.isEmpty()
                    ? "only " + matches.size() + " on screen match " + shown + ", not " + nth
                    : "nothing on screen matches " + shown, others(last, sameRole));
        }
        if (nth == 0 && matches.size() > 1) {
            StringBuilder sb = new StringBuilder().append(matches.size()).append(" components match ").append(shown)
                    .append(":");
            for (int i = 0; i < Math.min(matches.size(), LISTED); i++) {
                sb.append("\n  #").append(i + 1).append("  ").append(where(matches.get(i)));
            }
            throw new IllegalArgumentException(sb.append("\nSay which: put what it is inside in front (e.g. dialog "
                    + "\"Title\" > ").append(last).append("), add field=..., or #1..#").append(matches.size())
                    .append(" for one of them in this order.").toString());
        }
        Outline.Entry entry = matches.get(nth == 0 ? 0 : nth - 1);
        return new Found(entry.element, entry.text());
    }

    /** Whether the steps up to index i match ancestors of an entry, outermost first. */
    private static boolean inside(Outline.Entry from, List<Step> steps, int i) {
        if (i < 0) {
            return true;
        }
        for (Outline.Entry ancestor = from; ancestor != null; ancestor = ancestor.parent) {
            if (steps.get(i).matches(ancestor) && inside(ancestor.parent, steps, i - 1)) {
                return true;
            }
        }
        return false;
    }

    /** For the error when nothing matches: what there is instead. */
    private static String others(Step last, List<Outline.Entry> sameRole) {
        if (last.role == null) {
            return "";
        }
        if (sameRole.isEmpty()) {
            return "; there is no other " + last.role + " there either";
        }
        Set<String> names = new LinkedHashSet<String>();
        for (Outline.Entry entry : sameRole) {
            String name = nameOf(entry.line);
            names.add(name != null ? Text.quote(name) : entry.field != null ? "field=" + entry.field : "(no name)");
        }
        StringBuilder sb = new StringBuilder("; ").append(last.role).append(" there: ");
        int count = 0;
        for (String name : names) {
            if (count == LISTED) {
                sb.append(", … ").append(names.size() - LISTED).append(" more");
                break;
            }
            sb.append(count++ > 0 ? ", " : "").append(name);
        }
        return sb.toString();
    }

    private static String where(Outline.Entry entry) {
        String line = entry.line.length() > 100 ? entry.line.substring(0, 100) + "…" : entry.line;
        Outline.Entry top = entry;
        while (top.parent != null) {
            top = top.parent;
        }
        if (top == entry) {
            return line;
        }
        String name = nameOf(top.line);
        return line + "  (in " + roleOf(top.line) + (name == null ? "" : " " + Text.quote(name)) + ")";
    }

    private static String shown(List<Step> steps) {
        StringBuilder sb = new StringBuilder();
        for (Step step : steps) {
            sb.append(sb.length() > 0 ? " > " : "").append(step);
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- snapshot lines

    static String roleOf(String line) {
        int end = 0;
        while (end < line.length() && line.charAt(end) != ' ' && line.charAt(end) != '[') {
            end++;
        }
        return line.substring(0, end);
    }

    /** The quoted name right after the role (and the class, where the line has one), or null. */
    static String nameOf(String line) {
        String role = roleOf(line);
        int at = role.length();
        if (CLASS_FIRST.contains(role)) {
            at = skipSpaces(line, at);
            while (at < line.length() && line.charAt(at) != ' ' && line.charAt(at) != '[') {
                at++;
            }
        }
        at = skipSpaces(line, at);
        if (at >= line.length() || line.charAt(at) != '"') {
            return null;
        }
        StringBuilder name = new StringBuilder();
        readQuoted(line, at, name);
        return name.toString();
    }

    /** Snapshot lines cut long names short and end them with "…". */
    private static boolean sameName(String wanted, String shown) {
        if (shown == null) {
            return false;
        }
        if (shown.endsWith("…") && wanted.length() >= shown.length()) {
            return wanted.startsWith(shown.substring(0, shown.length() - 1));
        }
        return wanted.trim().equals(shown.trim());
    }

    // ---------------------------------------------------------------- parsing

    /** Fills the steps and returns the number after "#", or 0. */
    private static int parse(String locator, List<Step> steps) {
        Step step = new Step();
        int nth = 0;
        int at = 0;
        while (true) {
            at = skipSpaces(locator, at);
            if (at >= locator.length()) {
                break;
            }
            if (nth > 0) {
                throw bad(locator, "#" + nth + " must be the last part");
            }
            char c = locator.charAt(at);
            if (c == '>') {
                steps.add(checked(step, locator));
                step = new Step();
                at++;
            } else if (c == '"' || c == '/') {
                if (step.name != null || step.pattern != null) {
                    throw bad(locator, "two names in one part");
                }
                StringBuilder name = new StringBuilder();
                if (c == '"') {
                    at = readQuoted(locator, at, name);
                    step.name = name.toString();
                } else {
                    at = readRegex(locator, at, name);
                    int flags = 0;
                    if (at < locator.length() && locator.charAt(at) == 'i') {
                        flags = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
                        at++;
                    }
                    try {
                        step.pattern = Pattern.compile(name.toString(), flags);
                    } catch (java.util.regex.PatternSyntaxException e) {
                        throw bad(locator, "/" + name + "/ is not a regular expression (" + e.getDescription() + ")");
                    }
                }
            } else {
                int end = at;
                while (end < locator.length() && " \">".indexOf(locator.charAt(end)) < 0) {
                    end++;
                }
                String word = locator.substring(at, end);
                at = end;
                if (word.startsWith("#")) {
                    try {
                        nth = Integer.parseInt(word.substring(1));
                    } catch (NumberFormatException e) {
                        nth = 0;
                    }
                    if (nth < 1) {
                        throw bad(locator, word + " is not a position; the first match is #1");
                    }
                } else if (word.startsWith("field=") && word.length() > 6) {
                    step.field = word.substring(6);
                } else if (step.role != null || step.name != null || step.pattern != null || step.field != null) {
                    throw bad(locator, "unexpected " + Text.quote(word) + "; names go in double quotes");
                } else if (!ROLES.contains(word)) {
                    throw bad(locator, Text.quote(word) + " is not a role. Roles: " + ROLES);
                } else {
                    step.role = word;
                }
            }
        }
        steps.add(checked(step, locator));
        return nth;
    }

    private static Step checked(Step step, String locator) {
        if (step.role == null && step.name == null && step.pattern == null && step.field == null) {
            throw bad(locator, "an empty part");
        }
        return step;
    }

    private static IllegalArgumentException bad(String locator, String why) {
        return new IllegalArgumentException("Cannot read the locator " + locator + ": " + why
                + ". Examples: button \"Save\", field=txtName, dialog \"Confirm\" > button \"OK\", button \"...\" #2");
    }

    /** Reads a quoted string as {@link Text#quote} writes it; returns the index after the closing quote. */
    private static int readQuoted(String s, int openingQuote, StringBuilder into) {
        int at = openingQuote + 1;
        while (at < s.length() && s.charAt(at) != '"') {
            char c = s.charAt(at);
            if (c == '\\' && at + 1 < s.length() && (s.charAt(at + 1) == '"' || s.charAt(at + 1) == 'n')) {
                into.append(s.charAt(at + 1) == 'n' ? '\n' : '"');
                at += 2;
            } else {
                into.append(c);
                at++;
            }
        }
        return at + 1;
    }

    /** Reads /regex/ ("\/" is a slash inside it); returns the index after the closing slash. */
    private static int readRegex(String s, int openingSlash, StringBuilder into) {
        int at = openingSlash + 1;
        while (at < s.length() && s.charAt(at) != '/') {
            char c = s.charAt(at);
            if (c == '\\' && at + 1 < s.length()) {
                if (s.charAt(at + 1) != '/') {
                    into.append(c);
                }
                into.append(s.charAt(at + 1));
                at += 2;
            } else {
                into.append(c);
                at++;
            }
        }
        return at + 1;
    }

    private static int skipSpaces(String s, int at) {
        while (at < s.length() && s.charAt(at) == ' ') {
            at++;
        }
        return at;
    }
}
