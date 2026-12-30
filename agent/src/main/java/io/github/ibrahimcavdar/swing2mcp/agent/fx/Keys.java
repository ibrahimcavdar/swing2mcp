package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Text;

import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.shape.Shape;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The keyboard, and which scene acts as the one with the focus.
 *
 * <p>Key events are sent to a scene as the window system would ({@link FxInternals#key}), and JavaFX passes
 * them to the focus owner, to accelerators and mnemonics, and into open lists and menus, which have no
 * keyboard focus of their own. The user's keyboard and the window in front are never touched.
 *
 * <p>The application's window usually is not the active one. JavaFX then tells nobody that a field was entered
 * or left, so that nothing is checked or committed. So before any input the scene gets the {@link #focus},
 * and only the scene: the window's own focus is the window system's.
 *
 * <p>The names of keys and their errors are those of the Swing adapter.
 */
final class Keys {

    /** The scene we gave the focus. */
    private static WeakReference<Scene> focused = new WeakReference<Scene>(null);

    static final boolean MAC = System.getProperty("os.name", "").startsWith("Mac");

    private Keys() {
    }

    /** Modifier keys held during a click or stroke. AltGr is Ctrl and Alt for JavaFX, as on Windows. */
    static final class Modifiers {

        static final Modifiers NONE = new Modifiers(false, false, false, false, false);

        final boolean shift;
        final boolean ctrl;
        final boolean alt;
        final boolean meta;
        private final String names;

        private Modifiers(boolean shift, boolean ctrl, boolean alt, boolean meta, boolean altGraph) {
            this.shift = shift;
            this.ctrl = ctrl || altGraph;
            this.alt = alt || altGraph;
            this.meta = meta;
            StringBuilder sb = new StringBuilder();
            String[] all = {meta ? "Meta" : "", ctrl ? "Ctrl" : "", alt ? "Alt" : "", shift ? "Shift" : "",
                    altGraph ? "Alt Graph" : ""};
            for (String name : all) {
                sb.append(sb.length() > 0 && name.length() > 0 ? "+" : "").append(name);
            }
            this.names = sb.toString();
        }

        /** From the parameter "modifiers", e.g. "Ctrl", "Ctrl+Shift"; none when blank. */
        static Modifiers parse(String spec) {
            if (Text.isBlank(spec)) {
                return NONE;
            }
            List<String> parts = new ArrayList<String>();
            for (String part : spec.trim().split("\\s*[+,\\s]\\s*")) {
                if (part.length() > 0) {
                    parts.add(part);
                }
            }
            return of(parts, spec);
        }

        private static Modifiers of(List<String> names, String token) {
            boolean shift = false;
            boolean ctrl = false;
            boolean alt = false;
            boolean meta = false;
            boolean altGraph = false;
            for (String name : names) {
                String n = name.toUpperCase(Locale.ROOT);
                if (n.equals("CTRL") || n.equals("CONTROL")) {
                    ctrl = true;
                } else if (n.equals("ALT") || n.equals("OPTION")) {
                    alt = true;
                } else if (n.equals("SHIFT")) {
                    shift = true;
                } else if (n.equals("META") || n.equals("CMD") || n.equals("COMMAND")) {
                    meta = true;
                } else if (n.equals("ALTGR") || n.equals("ALT_GRAPH")) {
                    altGraph = true;
                } else {
                    throw new IllegalArgumentException("Unknown modifier " + Text.quote(name) + " in "
                            + Text.quote(token) + "; use Ctrl, Alt, Shift, Meta or AltGr");
                }
            }
            return new Modifiers(shift, ctrl, alt, meta, altGraph);
        }

        boolean isNone() {
            return names.length() == 0;
        }

        boolean isAltGraph() {
            return names.endsWith("Alt Graph");
        }

        /** "Ctrl+Shift", for messages. */
        @Override
        public String toString() {
            return names;
        }
    }

    /** One key press with modifiers, e.g. Ctrl+S. */
    static final class Stroke {
        final Modifiers held;
        final KeyCode code;
        /** What the key enters, or null. */
        final String typed;
        final String label;

        Stroke(Modifiers held, KeyCode code, String typed, String label) {
            this.held = held;
            this.code = code;
            this.typed = typed;
            this.label = label;
        }

        /** Alt+F4 is handled by the operating system, which asks the window to close; JavaFX never sees the key. */
        boolean closesWindow() {
            return code == KeyCode.F4 && held.toString().equals("Alt");
        }
    }

    // ---------------------------------------------------------------- names of keys

    private static final Map<String, String> ALIASES = new HashMap<String, String>();
    /** The key of characters that are no letter or digit; others are typed without one. */
    private static final Map<Character, KeyCode> SIGNS = new HashMap<Character, KeyCode>();

    static {
        String[] pairs = {
                "ESC", "ESCAPE", "RETURN", "ENTER", "DEL", "DELETE", "INS", "INSERT",
                "BACKSPACE", "BACK_SPACE", "BKSP", "BACK_SPACE", "PGUP", "PAGE_UP", "PAGEUP", "PAGE_UP",
                "PGDN", "PAGE_DOWN", "PAGEDOWN", "PAGE_DOWN", "ARROWUP", "UP", "ARROWDOWN", "DOWN",
                "ARROWLEFT", "LEFT", "ARROWRIGHT", "RIGHT",
                "MENU", "CONTEXT_MENU", "CONTEXTMENU", "CONTEXT_MENU", "APPS", "CONTEXT_MENU",
                "CAPSLOCK", "CAPS", "NUMLOCK", "NUM_LOCK", "SCROLLLOCK", "SCROLL_LOCK", "SPACEBAR", "SPACE",
                "SEPARATER", "SEPARATOR"};
        for (int i = 0; i < pairs.length; i += 2) {
            ALIASES.put(pairs[i], pairs[i + 1]);
        }
        Object[] signs = {' ', KeyCode.SPACE, '!', KeyCode.EXCLAMATION_MARK, '"', KeyCode.QUOTEDBL,
                '#', KeyCode.NUMBER_SIGN, '$', KeyCode.DOLLAR, '&', KeyCode.AMPERSAND, '\'', KeyCode.QUOTE,
                '(', KeyCode.LEFT_PARENTHESIS, ')', KeyCode.RIGHT_PARENTHESIS, '*', KeyCode.ASTERISK,
                '+', KeyCode.PLUS, ',', KeyCode.COMMA, '-', KeyCode.MINUS, '.', KeyCode.PERIOD, '/', KeyCode.SLASH,
                ':', KeyCode.COLON, ';', KeyCode.SEMICOLON, '<', KeyCode.LESS, '=', KeyCode.EQUALS,
                '>', KeyCode.GREATER, '@', KeyCode.AT, '[', KeyCode.OPEN_BRACKET, '\\', KeyCode.BACK_SLASH,
                ']', KeyCode.CLOSE_BRACKET, '^', KeyCode.CIRCUMFLEX, '_', KeyCode.UNDERSCORE,
                '`', KeyCode.BACK_QUOTE, '{', KeyCode.BRACELEFT, '}', KeyCode.BRACERIGHT,
                '\u20ac', KeyCode.EURO_SIGN, '\u00a1', KeyCode.INVERTED_EXCLAMATION_MARK};
        for (int i = 0; i < signs.length; i += 2) {
            SIGNS.put((Character) signs[i], (KeyCode) signs[i + 1]);
        }
    }

    /**
     * Parses "Enter", "Ctrl+S", "Shift+Tab", "Alt+F4", "F5", "a" or a space-separated sequence
     * such as "Tab Tab Enter".
     */
    static List<Stroke> parse(String spec) {
        if (Text.isBlank(spec)) {
            throw new IllegalArgumentException("Missing parameter: key (e.g. Enter, Escape, Tab, Ctrl+S, F5)");
        }
        List<Stroke> strokes = new ArrayList<Stroke>();
        for (String token : spec.trim().split("\\s+")) {
            strokes.add(parseStroke(token));
        }
        return strokes;
    }

    private static Stroke parseStroke(String token) {
        List<String> names = new ArrayList<String>();
        // "Ctrl++" means Ctrl and the plus key
        String key = token;
        while (key.length() > 1 && key.indexOf('+', 1) > 0) {
            int plus = key.indexOf('+', 1);
            names.add(key.substring(0, plus));
            key = key.substring(plus + 1);
        }
        Modifiers held = Modifiers.of(names, token);
        if (key.codePointCount(0, key.length()) == 1) {
            int ch = key.codePointAt(0);
            if (Character.isISOControl(ch) || !Character.isDefined(ch)) {
                throw new IllegalArgumentException("No key for " + Text.quote(key) + " in " + Text.quote(token));
            }
            if (Character.isLetter(ch)) {
                ch = held.shift ? Character.toUpperCase(ch) : Character.toLowerCase(ch);
            }
            KeyCode code = codeFor(ch);
            return new Stroke(held, code, typed(held, code, string(ch)), token);
        }
        KeyCode code = namedKey(key, token);
        return new Stroke(held, code, typed(held, code, namedChar(code)), token);
    }

    private static KeyCode namedKey(String name, String token) {
        String n = name.toUpperCase(Locale.ROOT);
        String[] candidates = {ALIASES.get(n.replace("_", "")), n,
                // PageUp -> PAGE_UP
                name.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT)};
        for (String candidate : candidates) {
            try {
                if (candidate != null && !candidate.equals("SHORTCUT")) { // no key: Ctrl or Cmd in key combinations
                    return KeyCode.valueOf(candidate);
                }
            } catch (IllegalArgumentException e) {
                // try the next spelling
            }
        }
        throw new IllegalArgumentException("Unknown key " + Text.quote(name) + " in " + Text.quote(token)
                + "; use names such as Enter, Escape, Tab, Space, Backspace, Delete, Up, Down, Left, Right, "
                + "Home, End, PageUp, PageDown, F1-F24, or a single character");
    }

    private static KeyCode codeFor(int ch) {
        if (ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z') {
            return KeyCode.valueOf(string(ch).toUpperCase(Locale.ROOT));
        }
        if (ch >= '0' && ch <= '9') {
            return KeyCode.valueOf("DIGIT" + (char) ch);
        }
        KeyCode sign = ch > Character.MAX_VALUE ? null : SIGNS.get((char) ch);
        return sign == null ? KeyCode.UNDEFINED : sign;
    }

    private static String namedChar(KeyCode code) {
        return code == KeyCode.ENTER ? "\r" : code == KeyCode.TAB ? "\t" : code == KeyCode.BACK_SPACE ? "\b"
                : code == KeyCode.ESCAPE ? "\u001b" : code == KeyCode.SPACE ? " " : null;
    }

    /** What a key enters with these modifiers (Windows gives control characters for Ctrl+letter). */
    private static String typed(Modifiers held, KeyCode code, String text) {
        return text != null && held.ctrl && !held.isAltGraph() && code.isLetterKey()
                ? string(code.getName().charAt(0) - 'A' + 1) : text;
    }

    private static String string(int codePoint) {
        return new String(Character.toChars(codePoint));
    }

    /** The strokes that type a text, one per character: "A" is Shift+A, a line break is Enter. */
    static List<Stroke> forText(String text) {
        List<Stroke> strokes = new ArrayList<Stroke>();
        String lines = text.replace("\r\n", "\n").replace('\r', '\n');
        for (int i = 0; i < lines.length(); ) {
            int ch = lines.codePointAt(i);
            i += Character.charCount(ch);
            if (ch == '\n') {
                strokes.add(new Stroke(Modifiers.NONE, KeyCode.ENTER, "\r", "Enter"));
            } else if (ch == '\t') {
                strokes.add(new Stroke(Modifiers.NONE, KeyCode.TAB, "\t", "Tab"));
            } else if (ch == '\b') {
                strokes.add(new Stroke(Modifiers.NONE, KeyCode.BACK_SPACE, "\b", "Backspace"));
            } else {
                strokes.add(new Stroke(Character.isUpperCase(ch) ? new Modifiers(true, false, false, false, false)
                        : Modifiers.NONE, codeFor(ch), string(ch), string(ch)));
            }
        }
        return strokes;
    }

    // ---------------------------------------------------------------- sending

    /**
     * The events of a stroke in the order a keyboard produces them, each a step of its own for
     * {@link FxSteps#perform}, so that what one causes (a focus change, a dialog) happens before the next.
     * They go to the window that has the keyboard at that moment.
     */
    static List<Runnable> events(Stroke stroke) {
        List<Runnable> events = new ArrayList<Runnable>();
        Modifiers held = stroke.held;
        boolean graph = held.isAltGraph();
        // A typed letter only needs Shift as a state, not as a separate key press.
        boolean silent = stroke.typed != null && stroke.typed.equals(stroke.label);
        List<KeyCode> keys = new ArrayList<KeyCode>();
        if (!silent) {
            add(keys, held.ctrl && !graph, KeyCode.CONTROL);
            add(keys, held.alt && !graph, KeyCode.ALT);
            add(keys, held.shift, KeyCode.SHIFT);
            add(keys, held.meta, KeyCode.META);
            add(keys, graph, KeyCode.ALT_GRAPH);
        }
        for (int i = 0; i < keys.size(); i++) {
            events.add(event(KeyEvent.KEY_PRESSED, keys.get(i), "", down(keys, i + 1)));
        }
        String text = stroke.typed == null ? "" : stroke.typed;
        events.add(event(KeyEvent.KEY_PRESSED, stroke.code, text, held));
        if (stroke.code == KeyCode.F10 && held.toString().equals("Shift") && !MAC) {
            events.add(menuRequest());
        }
        if (stroke.typed != null) {
            events.add(event(KeyEvent.KEY_TYPED, KeyCode.UNDEFINED, text, held));
        }
        events.add(event(KeyEvent.KEY_RELEASED, stroke.code, text, held));
        if (stroke.code == KeyCode.CONTEXT_MENU && held.isNone() && !MAC) {
            events.add(menuRequest());
        }
        for (int i = keys.size() - 1; i >= 0; i--) {
            events.add(event(KeyEvent.KEY_RELEASED, keys.get(i), "", down(keys, i)));
        }
        return events;
    }

    /** The window system makes a request for the context menu out of these keys; JavaFX sends it to the focus owner. */
    private static Runnable menuRequest() {
        return new Runnable() {
            public void run() {
                Window window = FxWindows.targetWindow();
                Scene scene = window == null ? null : window.getScene();
                if (FxInternals.hasPeer(scene)) {
                    Point2D origin = Pointer.origin(window);
                    try {
                        FxInternals.menu(scene, 0, 0, origin.getX(), origin.getY(), true);
                    } catch (Throwable e) {
                        FxSteps.uncaught(e);
                    }
                }
            }
        };
    }

    private static void add(List<KeyCode> keys, boolean held, KeyCode key) {
        if (held) {
            keys.add(key);
        }
    }

    private static Modifiers down(List<KeyCode> keys, int count) {
        List<KeyCode> down = keys.subList(0, count);
        return new Modifiers(down.contains(KeyCode.SHIFT), down.contains(KeyCode.CONTROL), down.contains(KeyCode.ALT),
                down.contains(KeyCode.META), down.contains(KeyCode.ALT_GRAPH));
    }

    private static Runnable event(final EventType<KeyEvent> type, final KeyCode code, final String text,
                                  final Modifiers held) {
        return new Runnable() {
            public void run() {
                Window window = FxWindows.targetWindow();
                Scene scene = window == null ? null : window.getScene();
                if (!FxInternals.hasPeer(scene)) {
                    if (type == KeyEvent.KEY_RELEASED) {
                        return; // the key closed the last window
                    }
                    throw new IllegalStateException("No visible window to send keys to");
                }
                focus(scene);
                if (!FxInternals.hasPeer(scene)) {
                    return;
                }
                KeyEvent event = new KeyEvent(type, text, text, code, held.shift, held.ctrl, held.alt, held.meta);
                try {
                    FxInternals.key(scene, event);
                } catch (Throwable e) {
                    FxSteps.uncaught(e);
                }
            }
        };
    }

    /**
     * What the operating system does on Alt+F4: it asks the window to close, and the application may refuse.
     * asked receives the window.
     */
    static Runnable closeRequest(final Window[] asked) {
        return new Runnable() {
            public void run() {
                Window window = FxWindows.targetWindow();
                asked[0] = window;
                if (window != null) {
                    try {
                        Event.fireEvent(window, new WindowEvent(window, WindowEvent.WINDOW_CLOSE_REQUEST));
                    } catch (Throwable e) {
                        FxSteps.uncaught(e);
                    }
                }
            }
        };
    }

    // ---------------------------------------------------------------- focus

    /**
     * On the JavaFX thread: the scene acts as the one with the keyboard focus, and the scene that did before
     * no longer does, unless its window really has the focus. A popup shares the focus with its window.
     */
    static void focus(Scene scene) {
        Window base = FxWindows.base(scene.getWindow());
        Scene main = base == null || base.getScene() == null ? scene : base.getScene();
        Scene before = focused.get();
        if (before != null && before != main && before.getWindow() != null && !before.getWindow().isFocused()
                && FxInternals.isFocused(before)) {
            FxInternals.setFocused(before, false);
        }
        focused = new WeakReference<Scene>(main);
        if (!FxInternals.isFocused(main)) {
            FxInternals.setFocused(main, true);
        }
        if (scene != main && FxInternals.hasPeer(scene) && !FxInternals.isFocused(scene)) {
            FxInternals.setFocused(scene, true);
        }
    }

    /** On the JavaFX thread: moves the focus to a node as a click or Tab would. */
    static void requestFocus(Node node) {
        FxWindows.noteWindow(FxWindows.windowOf(node));
        focus(node.getScene());
        inputOf(node).requestFocus();
    }

    /**
     * After a Swing dialog Swing tells a SwingNode late that its frame is active again, and JavaFX then gives the
     * SwingNode the focus although something else has it by now. The application has no part in that, so node gets
     * the focus again. Returns whether that was so.
     */
    static boolean backFromSwing(Node node) {
        Node owner = node.getScene() == null ? null : node.getScene().getFocusOwner();
        if (owner == null || owner == node || !FxInternals.isSwingNode(owner)) {
            return false;
        }
        node.requestFocus();
        return true;
    }

    /** Whether the keyboard goes to a node, or to a part of it. */
    static boolean hasFocus(Node node) {
        Node owner = node.getScene() == null ? null : node.getScene().getFocusOwner();
        return owner != null && (owner == inputOf(node) || Pointer.isInside(owner, node));
    }

    /** Whether a user could put the focus there at all. */
    static boolean isFocusable(Node node) {
        return node.isFocusTraversable()
                || !(node instanceof Label || node instanceof Shape || node instanceof ImageView);
    }

    /** Why the focus is not on target, for the result; moved tells that it was there. */
    static String focusRefused(Node target, boolean moved) {
        Node owner = target.getScene() == null ? null : target.getScene().getFocusOwner();
        return "The focus stayed on " + (owner == null ? "nothing" : FxSteps.describe(owner) + valueNote(owner))
                + (moved ? owner != null && FxInternals.isSwingNode(owner) ? ": Swing took it back"
                : ": the application took it back"
                : !isFocusable(target) ? ": " + FxSteps.describe(target) + " is not focusable" : "");
    }

    /** What takes the keys: the text field inside a spinner, an editable combo box or date picker. */
    static Node inputOf(Node node) {
        Node editor = node instanceof Spinner ? ((Spinner<?>) node).getEditor() : editorOf(node);
        return editor == null ? node : editor;
    }

    private static Node editorOf(Node node) {
        if (!(node instanceof ComboBoxBase) || !((ComboBoxBase<?>) node).isEditable()) {
            return null;
        }
        return node instanceof javafx.scene.control.ComboBox ? ((javafx.scene.control.ComboBox<?>) node).getEditor()
                : node instanceof javafx.scene.control.DatePicker
                ? ((javafx.scene.control.DatePicker) node).getEditor() : null;
    }

    /** " with value ..." for text components, for messages about the focus. */
    static String valueNote(Node node) {
        Node input = inputOf(node);
        return FxLookalikes.isText(input) && !FxText.isPassword(input)
                ? " with value " + Text.quote(FxLookalikes.text(input), 80) : "";
    }
}
