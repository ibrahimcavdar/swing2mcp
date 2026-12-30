package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import static io.github.ibrahimcavdar.swing2mcp.agent.Args.intParam;
import static io.github.ibrahimcavdar.swing2mcp.agent.Args.optInt;

import io.github.ibrahimcavdar.swing2mcp.agent.Locators;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.NotReady;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.Stopped;

import javafx.geometry.Point2D;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.DatePicker;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.MouseButton;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * click, hover, type_text and press_key, with the words of the Swing adapter in their results.
 *
 * <p>An action resolves its target, waits until a user could use it ({@link FxSteps#whenUsable}), and runs
 * the steps it gets from {@link Pointer} and {@link Keys} through {@link FxSteps#perform}. Rows, items and
 * column headers are found by {@link FxItems#spot}; an item of a closed menu goes to {@link FxMenus#click}.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
final class FxActions {

    /** JavaFX 8 keeps sending Enter to the list of a combo box that a cell showed, also after it has closed. */
    private static final String NOT_COMMITTED = "\nThe cell is still being edited: the application or JavaFX did not "
            + "take the Enter. mode=set with submit=true commits without keys.";

    private final Locators locators;

    FxActions(Locators locators) {
        this.locators = locators;
    }

    // ---------------------------------------------------------------- mouse

    Result click(final Map<String, String> p) throws Exception {
        final Object element = FxSteps.resolve(locators, p, "ref");
        final int count = intParam(p, "clickCount", 1);
        final MouseButton button = button(p.get("button"));
        final Keys.Modifiers held = Keys.Modifiers.parse(p.get("modifiers"));
        final StringBuilder waited = new StringBuilder();
        if (element instanceof MenuItem && count == 1 && button == MouseButton.PRIMARY && held.isNone()
                && FxMenus.shownNode((MenuItem) element) == null) {
            return new FxMenus(locators).click((MenuItem) element, p);
        }
        final Pointer.Aim aim = aim(element, p);
        Pointer.Spot spot = FxSteps.whenUsable(nodeOf(element), p, waited, new Callable<Pointer.Spot>() {
            public Pointer.Spot call() {
                return aim.spot();
            }
        });

        List<Runnable> steps = Pointer.click(aim, count, button, held);
        final Node node = spot.node;
        final Node[] owner = new Node[2]; // before and right after the press
        final PopupWindow[] taker = new PopupWindow[1];
        if (count > 0) {
            final Runnable press = steps.get(1);
            steps.set(1, new Runnable() {
                public void run() {
                    owner[0] = focusOwner(node);
                    PopupWindow popup = takerOfPress(node);
                    press.run();
                    owner[1] = focusOwner(node);
                    taker[0] = popup != null && !popup.isShowing() ? popup : null;
                }
            });
        }
        String verb = count == 2 ? "Double-clicked " : button == MouseButton.SECONDARY ? "Right-clicked "
                : button == MouseButton.MIDDLE ? "Middle-clicked " : "Clicked ";
        if (!held.isNone()) {
            verb = held + "+" + verb.substring(0, 1).toLowerCase(Locale.ROOT) + verb.substring(1);
        }
        Result result = FxSteps.perform(waited + verb + describe(element) + spot.what, steps, 0);
        String refused = owner[0] == null || owner[1] == null || owner[0] == owner[1] || !result.settled ? null
                : focusTakenBack(node, owner[0], owner[1]);
        String note = (refused == null ? "" : "\n" + refused + ".") + (taker[0] == null ? ""
                : "\nAn open popup closed and took this click, as it does for a user; click again if it had no effect.");
        return note.length() == 0 ? result : new Result(result.message + note, result.settled, result.failed);
    }

    /**
     * Request threads only, after a click on node: why the focus is where it was before, although the click had
     * moved it to a node; or null. A SwingNode gets another chance, see {@link Keys#backFromSwing}.
     */
    private static String focusTakenBack(final Node node, final Node before, final Node moved) throws Exception {
        for (int i = 0; ; i++) {
            final boolean last = i == 3;
            String why = FxThread.call(new Callable<String>() {
                public String call() {
                    return focusOwner(node) != before || !Pointer.isInside(node, moved) ? null
                            : !last && Keys.backFromSwing(moved) ? "" : Keys.focusRefused(moved, true);
                }
            }, FxThread.CHECK_TIMEOUT_MS);
            if (why == null || why.length() > 0) {
                return why;
            }
            Waiting.sleep(100);
        }
    }

    /** An open popup that closes when the mouse is pressed elsewhere in its window and swallows that press. */
    private static PopupWindow takerOfPress(Node node) {
        Window window = FxWindows.windowOf(node);
        for (PopupWindow popup : window == null ? new ArrayList<PopupWindow>() : FxWindows.popups(window)) {
            if (popup.isAutoHide() && popup.getConsumeAutoHidingEvents()) {
                return popup;
            }
        }
        return null;
    }

    /**
     * Moves the mouse over a component (its middle, x/y inside it, or an item as in click) without pressing a
     * button. With wheel=N the wheel is turned there as well, one event per notch; positive is down.
     */
    Result hover(final Map<String, String> p) throws Exception {
        final Object element = FxSteps.resolve(locators, p, "ref");
        final Keys.Modifiers held = Keys.Modifiers.parse(p.get("modifiers"));
        Integer x = optInt(p, "x");
        Integer y = optInt(p, "y");
        Integer wheel = optInt(p, "wheel");
        if (wheel != null && Math.abs(wheel) > 100) {
            throw new IllegalArgumentException("wheel must be between -100 and 100 notches");
        }
        final Pointer.Aim aim = aim(element, p);
        StringBuilder waited = new StringBuilder();
        Pointer.Spot spot = FxSteps.whenUsable(nodeOf(element), p, waited, new Callable<Pointer.Spot>() {
            public Pointer.Spot call() {
                return aim.spot();
            }
        });
        int notches = wheel == null ? 0 : Math.abs(wheel);
        String turned = notches == 0 ? "" : " and turned the wheel " + notches + (notches == 1 ? " notch " : " notches ")
                + (wheel > 0 ? "down" : "up") + (held.isNone() ? "" : " holding " + held);
        return FxSteps.perform(waited + "Moved the mouse over " + describe(element)
                + (x != null && y != null ? " at " + x + ", " + y : spot.what) + turned,
                Pointer.hover(aim, wheel == null ? 0 : wheel, held), 0);
    }

    /** Where the parameters x and y, or row, col, value and header, send the mouse; else the middle. */
    static Pointer.Aim aim(final Object element, final Map<String, String> p) {
        final Integer x = optInt(p, "x");
        final Integer y = optInt(p, "y");
        if (element instanceof Window || element instanceof Scene) {
            return Pointer.in(element instanceof Window ? (Window) element : ((Scene) element).getWindow(), x, y);
        }
        if (element instanceof MenuItem) {
            return new Pointer.Aim() {
                public Pointer.Spot spot() {
                    MenuItem item = (MenuItem) element;
                    Node shown = FxMenus.shownNode(item);
                    if (shown == null) {
                        throw new NotReady(FxSteps.describe(item) + " is not visible", "; its menu is closed");
                    }
                    if (item.isDisable()) {
                        throw new NotReady(FxSteps.describe(item) + " is disabled");
                    }
                    return Pointer.at(shown, x, y).spot();
                }
            };
        }
        if (!(element instanceof Node)) {
            throw new IllegalArgumentException(FxSteps.describe(element) + " cannot be clicked by itself; "
                    + "use what contains it");
        }
        final Node node = (Node) element;
        return new Pointer.Aim() {
            private Pointer.Spot before;

            public Pointer.Spot spot() {
                FxSteps.ensureUsable(node);
                Pointer.Spot item = x != null && y != null && !"true".equalsIgnoreCase(p.get("header")) ? null
                        : FxItems.spot(node, p, before);
                before = item;
                if (item == null) {
                    Point2D at = x == null || y == null ? FxLookalikes.switchPoint(node) : null;
                    if (at == null) {
                        return Pointer.at(node, x, y).spot();
                    }
                    Pointer.ensureReachable(node, at, node);
                    return new Pointer.Spot(node, at, "");
                }
                Pointer.ensureReachable(item.node, item.point, node);
                return item;
            }
        };
    }

    private static Node nodeOf(Object element) {
        return element instanceof Node ? (Node) element : null;
    }

    private static Node focusOwner(Node node) {
        return node.getScene() == null ? null : node.getScene().getFocusOwner();
    }

    /** left (default), right or middle. */
    static MouseButton button(String name) {
        if (Text.isBlank(name) || "left".equalsIgnoreCase(name.trim())) {
            return MouseButton.PRIMARY;
        }
        if ("right".equalsIgnoreCase(name.trim())) {
            return MouseButton.SECONDARY;
        }
        if ("middle".equalsIgnoreCase(name.trim())) {
            return MouseButton.MIDDLE;
        }
        throw new IllegalArgumentException("button must be left, right or middle");
    }

    /** From a request thread; a busy application gets no better answer than the type of the element. */
    private static String describe(final Object element) {
        try {
            return FxThread.call(new Callable<String>() {
                public String call() {
                    return FxSteps.describe(element);
                }
            }, FxThread.CHECK_TIMEOUT_MS);
        } catch (Exception e) {
            return element.getClass().getSimpleName();
        }
    }

    // ---------------------------------------------------------------- text

    Result type(final Map<String, String> p) throws Exception {
        Object element = FxSteps.resolve(locators, p, "ref");
        if (!(element instanceof Node)) {
            throw new IllegalArgumentException(FxSteps.describe(element)
                    + " does not accept text; use click or select_option");
        }
        final Node c = (Node) element;
        final String text = p.get("text") == null ? "" : p.get("text");
        final boolean submit = "true".equalsIgnoreCase(p.get("submit"));
        final boolean append = "true".equalsIgnoreCase(p.get("append"));
        final StringBuilder waited = new StringBuilder();
        String what = FxSteps.whenUsable(c, p, waited, new Callable<String>() {
            public String call() {
                FxSteps.ensureUsableByKeys(c);
                if (FxLookalikes.isText(c)) {
                    if (!FxLookalikes.isEditable(c)) {
                        throw new NotReady(FxSteps.describe(c) + " is read-only");
                    }
                } else if (c instanceof Spinner && !((Spinner) c).isEditable()) {
                    throw new IllegalArgumentException(FxSteps.describe(c)
                            + " does not accept text; use press_key Up or Down");
                } else if (Keys.inputOf(c) == c) {
                    throw new IllegalArgumentException(FxSteps.describe(c)
                            + " does not accept text; use click or select_option");
                }
                return FxSteps.describe(c);
            }
        });

        leaveSwing(c);
        String mode = p.get("mode") == null ? "keys" : p.get("mode").trim().toLowerCase(Locale.ROOT);
        String done = waited + (append ? "Appended text to " : "Typed into ") + what
                + (submit ? " and pressed Enter" : "");
        if (mode.equals("keys")) {
            return typeKeys(c, text, append, submit, done);
        }
        if (mode.equals("os")) {
            return typeOs(c, text, append, submit, done + " (keys through the operating system)");
        }
        if (!mode.equals("set")) {
            throw new IllegalArgumentException("mode must be keys (default), set or os");
        }
        return withNote(FxSteps.perform(done + " (text set directly, no key events)", new Runnable() {
            public void run() {
                Keys.requestFocus(c);
                set(c, text, append, submit);
            }
        }), c, text, append, submit, "the text");
    }

    private static void set(Node c, String text, boolean append, boolean submit) {
        Node input = Keys.inputOf(c);
        if (input instanceof TextInputControl && ((TextInputControl) input).textProperty().isBound()) {
            throw new Stopped("Did not set the text: " + FxSteps.describe(c)
                    + " shows a value that the application computes (its text is bound).");
        }
        if (FxLookalikes.isText(c)) {
            FxLookalikes.set(c, text, append);
            if (submit && c instanceof TextField) {
                c.fireEvent(new ActionEvent(c, c));
            }
            return;
        }
        TextField editor = (TextField) input;
        editor.setText(append ? FxText.exact(editor) + text : text);
        StringConverter converter = c instanceof Spinner && ((Spinner) c).getValueFactory() != null
                ? ((Spinner) c).getValueFactory().getConverter()
                : c instanceof ComboBox ? ((ComboBox) c).getConverter()
                : c instanceof DatePicker ? ((DatePicker) c).getConverter() : null;
        if (converter == null) {
            return;
        }
        Object value;
        try {
            value = converter.fromString(editor.getText());
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(c.getClass().getSimpleName() + " rejected value " + text);
        }
        if (c instanceof Spinner) {
            ((Spinner) c).getValueFactory().setValue(value);
        } else {
            ((ComboBoxBase) c).setValue(value);
        }
    }

    /**
     * Types with real key events: focuses the field like a click would (what the previous field does when it
     * is left happens), selects the old text unless appending, then sends each character as key pressed, typed
     * and released to whatever has the focus at that moment.
     */
    private Result typeKeys(final Node c, final String text, final boolean append, final boolean submit,
                            String description) {
        final Node input = Keys.inputOf(c);
        final Window window = FxWindows.windowOf(c);
        final List<Keys.Stroke> strokes = Keys.forText(text);
        final int[] typed = new int[1];
        List<Runnable> steps = focusSteps(c, "Did not type. ");
        steps.add(new Runnable() {
            public void run() {
                if (FxLookalikes.isText(input)) {
                    if (append) {
                        FxLookalikes.caretToEnd(input);
                    } else {
                        FxLookalikes.selectAll(input);
                    }
                }
            }
        });
        if (!append && text.length() == 0) {
            steps.addAll(Keys.events(Keys.forText("\b").get(0)));
        }
        for (int i = 0; i < strokes.size(); i++) {
            final int index = i;
            List<Runnable> events = Keys.events(strokes.get(i));
            final Runnable first = events.get(0);
            events.set(0, new Runnable() {
                public void run() {
                    Window modal = FxWindows.blockerOf(window);
                    String why = modal != null ? "modal dialog " + Text.quote(FxWindows.title(modal)) + " opened"
                            : !window.isShowing() ? "the window was closed" : null;
                    if (why != null) {
                        throw new Stopped("Stopped after " + index + " of " + strokes.size() + " characters: " + why
                                + ".");
                    }
                    typed[0] = index + 1;
                    first.run();
                }
            });
            steps.addAll(events);
        }
        if (submit) {
            steps.addAll(Keys.events(Keys.forText("\n").get(0)));
        }
        Result result = FxSteps.perform(description, steps, 0);
        return typed[0] < strokes.size() ? result : withNote(result, c, text, append, submit, "some keys");
    }

    /** Adds what a caller would not expect to find in the field now; rejected is what the application may have refused. */
    private static Result withNote(Result result, final Node c, final String text, final boolean append,
                                   final boolean submit, final String rejected) {
        final Node input = Keys.inputOf(c);
        if (result.failed || !result.settled || !FxLookalikes.isText(input)) {
            return result;
        }
        String note = null;
        try {
            note = FxThread.call(new Callable<String>() {
                public String call() {
                    return submit ? FxItemsSelect.isInEditedCell(c) ? NOT_COMMITTED : null
                            : noteAfterTyping(c, input, text, append, rejected);
                }
            }, FxThread.CHECK_TIMEOUT_MS);
        } catch (Exception ignored) {
            // only a hint
        }
        return note == null ? result : new Result(result.message + note, result.settled, result.failed);
    }

    /** What a caller would not expect to find in the field now, or null. */
    private static String noteAfterTyping(Node c, Node input, String text, boolean append,
                                          String rejected) {
        String now = FxLookalikes.text(input);
        if (FxText.isPassword(input)) {
            return append || now.length() == text.length() ? null
                    : "\nThe field has " + now.length() + " characters, not " + text.length()
                    + ": the application changed or rejected " + rejected + ".";
        }
        String wanted = text.replace("\r\n", "\n").replace('\r', '\n');
        String note = (append ? now.endsWith(wanted) : now.equals(wanted)) ? ""
                : "\nThe field now contains " + Text.quote(now, 200) + ": the application changed or rejected "
                + rejected + ".";
        String value = committed(c);
        if (value != null && !value.equals(now)) {
            boolean leaving = c instanceof Spinner ? FxInternals.spinnerCommitsOnFocusLoss() : c instanceof ComboBox;
            note += "\nThe " + (c instanceof Spinner ? "spinner" : c instanceof DatePicker ? "date picker" : "combo box")
                    + " still has the value " + Text.quote(value) + ": it takes the typed text over when Enter is "
                    + "pressed (submit=true, or press_key Enter)"
                    + (leaving ? " or when a click moves the focus elsewhere." : ".");
        }
        return note.length() == 0 ? null : note;
    }

    /** The value of a control with an editor as its editor would show it; null for a plain text field. */
    private static String committed(Node c) {
        if (FxLookalikes.isText(c)) {
            return null;
        }
        Object value = c instanceof Spinner ? ((Spinner) c).getValue() : ((ComboBoxBase) c).getValue();
        StringConverter converter = c instanceof Spinner
                ? ((Spinner) c).getValueFactory() == null ? null : ((Spinner) c).getValueFactory().getConverter()
                : c instanceof ComboBox ? ((ComboBox) c).getConverter() : ((DatePicker) c).getConverter();
        try {
            String shown = converter == null ? FxText.valueOf(value) : converter.toString(value);
            return shown == null ? "" : shown;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Result typeOs(Node c, final String text, final boolean append, boolean submit, String description)
            throws Exception {
        final Node input = Keys.inputOf(c);
        FxOsKeys keys = FxOsKeys.open(c);
        try {
            if (FxLookalikes.isText(input)) {
                FxThread.call(new Callable<Object>() {
                    public Object call() {
                        if (append) {
                            FxLookalikes.caretToEnd(input);
                        } else {
                            FxLookalikes.selectAll(input);
                        }
                        return null;
                    }
                }, FxThread.CHECK_TIMEOUT_MS);
            }
            if (!append && text.length() == 0) {
                keys.type("\b");
            }
            keys.type(text);
            if (submit) {
                keys.type("\n");
            }
            keys.finish();
        } finally {
            keys.close();
        }
        Result result = FxSteps.perform(description, new ArrayList<Runnable>(), 0);
        if (submit || !result.settled || !FxLookalikes.isText(input) || FxText.isPassword(input)) {
            return result;
        }
        String now = FxThread.call(new Callable<String>() {
            public String call() {
                return FxLookalikes.text(input);
            }
        }, FxThread.CHECK_TIMEOUT_MS);
        boolean expected = append ? now.endsWith(text) : now.equals(text);
        return expected ? result : new Result(result.message + "\nThe field now contains " + Text.quote(now, 200)
                + ": the keyboard layout or the application changed some keys.", result.settled, result.failed);
    }

    // ---------------------------------------------------------------- keys

    /** Presses keys (e.g. "Enter", "Ctrl+S", "Tab Tab") in what has the focus, or in ref after focusing it. */
    Result pressKey(final Map<String, String> p) throws Exception {
        List<Keys.Stroke> strokes = Keys.parse(p.get("key"));
        final Object element = Text.isBlank(p.get("ref")) ? null : FxSteps.resolve(locators, p, "ref");
        if (element != null && !(element instanceof Node) && !(element instanceof Window)) {
            throw new IllegalArgumentException(FxSteps.describe(element) + " does not take keys");
        }
        final Node c = element instanceof Node ? (Node) element : null;
        StringBuilder waited = new StringBuilder();
        final Object[] swing = new Object[1];
        String target = FxSteps.whenUsable(c, p, waited, new Callable<String>() {
            public String call() {
                if (c != null) {
                    FxSteps.ensureUsableByKeys(c);
                    FxWindows.noteWindow(FxWindows.windowOf(c));
                    return FxSteps.describe(c);
                }
                Window window = element != null ? (Window) element : FxWindows.targetWindow();
                if (window == null || !window.isShowing()) {
                    throw new NotReady("No visible window to send keys to");
                }
                FxSteps.ensureNotBlocked(window);
                if (element != null) {
                    FxWindows.noteWindow(window);
                    return FxSteps.describe(window);
                }
                Node owner = FxWindows.focusOwner();
                swing[0] = owner == null ? null : FxInternals.swingContent(owner);
                return owner != null ? FxSteps.describe(owner) : "window " + Text.quote(FxWindows.title(window));
            }
        });
        String inside = swing[0] == null ? null : FxEmbedding.focusIn(swing[0]);
        target = inside == null ? target : inside;
        StringBuilder labels = new StringBuilder();
        for (Keys.Stroke s : strokes) {
            labels.append(labels.length() > 0 ? " " : "").append(s.label);
        }
        String description = waited + "Pressed " + labels + " in " + target;
        if ("os".equalsIgnoreCase(p.get("mode"))) {
            FxOsKeys keys = FxOsKeys.open(c);
            try {
                for (Keys.Stroke s : strokes) {
                    keys.stroke(s);
                }
                keys.finish();
            } finally {
                keys.close();
            }
            return withFocus(FxSteps.perform(description + " (keys through the operating system)",
                    new ArrayList<Runnable>(), 0));
        }
        if (c != null) {
            leaveSwing(c);
        }
        List<Runnable> steps = c == null ? new ArrayList<Runnable>() : focusSteps(c, "Did not press keys. ");
        final Window[] asked = new Window[1];
        for (Keys.Stroke s : strokes) {
            if (s.closesWindow()) {
                steps.add(Keys.closeRequest(asked));
                description += " (" + s.label
                        + " closes the window: sent a window-closing event, as the operating system does)";
            } else {
                steps.addAll(Keys.events(s));
            }
        }
        Result result = FxSteps.perform(description, steps, 0);
        if (asked[0] != null && result.settled && asked[0].isShowing()) {
            result = new Result(result.message + "\nThe window is still open: the application did not let it close"
                    + ", or asks first.", true, result.failed);
        }
        return withFocus(result);
    }

    /**
     * Request threads only, before keys go to a node: if the focus is in Swing content of the same window, it is
     * moved now, and brought back if Swing takes it once more; else half of the text would end up there.
     */
    private static void leaveSwing(final Node node) throws Exception {
        boolean moved = FxThread.call(new Callable<Boolean>() {
            public Boolean call() {
                Node owner = focusOwner(node);
                if (owner == null || !FxInternals.isSwingNode(owner) || !Keys.isFocusable(node)) {
                    return false;
                }
                Keys.requestFocus(node);
                return true;
            }
        }, FxThread.CHECK_TIMEOUT_MS);
        for (int i = 0; moved && i < 3; i++) {
            Waiting.sleep(100);
            FxThread.call(new Callable<Object>() {
                public Object call() {
                    return Keys.backFromSwing(Keys.inputOf(node));
                }
            }, FxThread.CHECK_TIMEOUT_MS);
        }
    }

    /**
     * Moves the focus to a node like a click would, then (after what the application does about it) checks that
     * it is still there; if not, the action stops with the reason.
     */
    static List<Runnable> focusSteps(final Node node, final String stopPrefix) {
        final boolean[] moved = new boolean[1];
        List<Runnable> steps = new ArrayList<Runnable>();
        steps.add(new Runnable() {
            public void run() {
                if (Keys.isFocusable(node)) {
                    Keys.requestFocus(node);
                    moved[0] = Keys.hasFocus(node);
                }
            }
        });
        steps.add(new Runnable() {
            public void run() {
                if (!Keys.hasFocus(node)) {
                    throw new Stopped(stopPrefix + Keys.focusRefused(node, moved[0]) + ".");
                }
            }
        });
        return steps;
    }

    /** Adds where the keyboard focus is now, which matters after Tab and Enter. */
    private static Result withFocus(Result result) {
        if (result.failed || !result.settled) {
            return result;
        }
        try {
            final Object[] swing = new Object[1];
            String focus = FxThread.call(new Callable<String>() {
                public String call() {
                    Node owner = FxWindows.focusOwner();
                    swing[0] = owner == null ? null : FxInternals.swingContent(owner);
                    return owner == null ? null : FxSteps.describe(owner) + Keys.valueNote(owner);
                }
            }, FxThread.CHECK_TIMEOUT_MS);
            String inside = swing[0] == null ? null : FxEmbedding.focusIn(swing[0]);
            focus = inside == null ? focus : inside;
            return focus == null ? result : new Result(result.message + "\nFocus is now on " + focus + ".", true, false);
        } catch (Exception e) {
            return result;
        }
    }
}
