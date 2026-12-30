package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.DialogButtons;
import io.github.ibrahimcavdar.swing2mcp.agent.Locators;
import io.github.ibrahimcavdar.swing2mcp.agent.RefRegistry;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.NotReady;

import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.DialogPane;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.MouseButton;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * handle_dialog: what a dialog says, which buttons it offers, and answering it like a user. Buttons can be
 * named by their text or by their role (ok, yes, no, cancel...), which JavaFX keeps with the button
 * ({@code ButtonData}), so it does not depend on the language of the user interface.
 *
 * <p>Dialogs refuse to close more often than in Swing: JavaFX itself ignores the close box and Escape of one
 * that has no cancel button. So every answer looks whether the dialog went away.
 *
 * <p>File, folder and print dialogs always belong to the operating system. They are no windows of JavaFX and
 * cannot even be closed from here; {@link #openNative} tells that one is open, so that nobody waits for the
 * application or uses windows that a user could not reach.
 */
final class FxDialogs {

    private static final int MAX_DEPTH = 200;

    private final Locators locators;

    FxDialogs(Locators locators) {
        this.locators = locators;
    }

    // ---------------------------------------------------------------- dialogs of the operating system

    /** Stands for an open dialog of the operating system, which is no object of JavaFX. */
    static final class Native {
        static final String WHY = "it belongs to the operating system, not to JavaFX, so what is inside cannot be "
                + "seen or used here, and it cannot be closed from here; the application waits for the user's answer";

        private final String kind;

        private Native(String kind) {
            this.kind = kind;
        }

        /** How messages name it. */
        String words() {
            return "the operating system's " + kind + " dialog";
        }

        /** For what it keeps from being used. */
        String blocker() {
            return words() + " (" + WHY + ")";
        }
    }

    /** Kept while it is open: refs hold their objects weakly. */
    private static Native open;

    /**
     * On the JavaFX thread: the dialog of the operating system that the application has open, or null. While
     * it is open the application is inside the call that shows it, and tasks like the one that asks here run
     * on top of that call.
     */
    static Native openNative() {
        String kind = null;
        for (StackTraceElement at : Thread.currentThread().getStackTrace()) {
            String type = at.getClassName();
            String method = at.getMethodName();
            if (type.equals("com.sun.glass.ui.CommonDialogs")) {
                kind = method.equals("showFolderChooser") ? "folder" : method.equals("showFileChooser") ? "file" : null;
            } else if (type.startsWith("com.sun.prism.j2d.") && type.endsWith(".J2DPrinterJob")) {
                kind = method.startsWith("showPrintDialog") ? "print"
                        : method.startsWith("showPageDialog") ? "page setup" : null;
            }
            if (kind != null) {
                break;
            }
        }
        if (kind == null) {
            open = null;
        } else if (open == null || !open.kind.equals(kind)) {
            open = new Native(kind);
        }
        return open;
    }

    private static void refuseNative(Native dialog) {
        throw new IllegalArgumentException("The dialog that is open is " + dialog.words() + ", not a JavaFX one: "
                + "nothing can be picked and no button pressed in it from here, and it cannot be closed from here "
                + "either. Answering it needs the real keyboard or a tool for the operating system; until then the "
                + "application waits");
    }

    // ---------------------------------------------------------------- what a dialog says

    /** The dialog to answer: the open modal dialog, else the most recently opened one. */
    private static Window current() {
        Window modal = FxWindows.modal();
        if (modal != null) {
            return modal;
        }
        Window found = null;
        for (Window window : FxWindows.stages()) {
            if (FxWindows.role(window).equals("dialog")) {
                found = window;
            }
        }
        return found;
    }

    /** dialog "Title" (error: "message"), for results. */
    static String summary(Window window) {
        StringBuilder sb = new StringBuilder("dialog ").append(Text.quote(FxWindows.title(window)));
        DialogPane pane = FxWindows.dialogPane(window);
        if (pane != null) {
            String type = messageType(pane);
            sb.append(" (").append(type == null ? "message" : type).append(": ")
                    .append(Text.quote(message(pane), 300)).append(')');
        }
        return sb.toString();
    }

    /** The kind of an Alert or input dialog, in the words for a Swing message box; null for other windows. */
    static String messageType(DialogPane pane) {
        if (pane == null) {
            return null;
        }
        // the dialog is not reachable from its pane, but it marks the pane for the style sheets
        List<String> marks = pane.getStyleClass();
        for (String type : new String[]{"error", "warning", "information"}) {
            if (marks.contains(type)) {
                return type;
            }
        }
        if (marks.contains("confirmation") || marks.contains("text-input-dialog") || marks.contains("choice-dialog")) {
            return "question";
        }
        return marks.contains("alert") ? "message" : null;
    }

    /** The header and the text of a dialog, or the texts in the nodes the application put there instead. */
    private static String message(DialogPane pane) {
        String header = pane.getHeader() != null ? FxText.inside(pane.getHeader()) : FxText.plain(pane.getHeaderText());
        // an input dialog has its text next to the field, both in one node, and as the pane's text too
        String content = FxText.plain(pane.getContentText());
        if (content.length() == 0 && pane.getContent() != null) {
            content = FxText.inside(pane.getContent());
        }
        return header.length() == 0 || content.length() == 0 ? header + content : header + "\n" + content;
    }

    // ---------------------------------------------------------------- its buttons and its field

    private static Node root(Window window) {
        return window.getScene() == null ? null : window.getScene().getRoot();
    }

    /** Buttons that can be pressed now, in the order of the window. */
    private static void collectButtons(Node node, List<ButtonBase> into, int depth) {
        if (node == null || !FxWindows.isVisible(node) || depth > MAX_DEPTH) {
            return;
        }
        if (node instanceof ButtonBase && !node.isDisabled()) {
            into.add((ButtonBase) node);
        }
        for (Node child : FxTree.children(node)) {
            collectButtons(child, into, depth + 1);
        }
    }

    /** The button of a dialog that a text or role means; null for "close", the window's close box. */
    private static ButtonBase button(Window window, String name) {
        List<ButtonBase> buttons = new ArrayList<ButtonBase>();
        collectButtons(root(window), buttons, 0);
        String wanted = name.trim();
        List<String> texts = new ArrayList<String>();
        boolean named = false;
        for (ButtonBase button : buttons) {
            texts.add(FxText.of(button));
            named |= FxText.of(button).equalsIgnoreCase(wanted);
        }
        // the application may give any button any role: what a button says comes first
        ButtonBase role = named ? null : withRole(buttons, wanted);
        if (role != null) {
            return role;
        }
        int found = DialogButtons.find(texts, new ArrayList<String>(), wanted);
        if (found == DialogButtons.NONE) {
            throw DialogButtons.none(texts, wanted, summary(window));
        }
        return found == DialogButtons.CLOSE ? null : buttons.get(found);
    }

    /** The button with a role: of several the default button, else the first. */
    private static ButtonBase withRole(List<ButtonBase> buttons, String role) {
        ButtonBar.ButtonData data = data(role.toLowerCase(Locale.ROOT));
        ButtonBase found = null;
        for (ButtonBase button : buttons) {
            if (data != null && ButtonBar.getButtonData(button) == data) {
                if (button instanceof javafx.scene.control.Button
                        && ((javafx.scene.control.Button) button).isDefaultButton()) {
                    return button;
                }
                found = found == null ? button : found;
            }
        }
        return found;
    }

    private static ButtonBar.ButtonData data(String role) {
        return role.equals("ok") ? ButtonBar.ButtonData.OK_DONE
                : role.equals("yes") ? ButtonBar.ButtonData.YES
                : role.equals("no") ? ButtonBar.ButtonData.NO
                : role.equals("cancel") ? ButtonBar.ButtonData.CANCEL_CLOSE
                : role.equals("apply") ? ButtonBar.ButtonData.APPLY
                : role.equals("finish") ? ButtonBar.ButtonData.FINISH
                : role.equals("next") ? ButtonBar.ButtonData.NEXT_FORWARD
                : role.equals("back") ? ButtonBar.ButtonData.BACK_PREVIOUS : null;
    }

    /** What a user types the answer into (a text field, else a box to choose from), or null. */
    private static Node inputField(Node root) {
        Node[] found = new Node[2];
        findFields(root, found, 0);
        return found[0] != null ? found[0] : found[1];
    }

    private static void findFields(Node node, Node[] found, int depth) {
        if (node == null || found[0] != null || !FxWindows.isVisible(node) || depth > MAX_DEPTH) {
            return;
        }
        boolean text = node instanceof TextInputControl && ((TextInputControl) node).isEditable()
                || node instanceof ComboBoxBase && Keys.inputOf(node) != node
                || node instanceof Spinner && ((Spinner<?>) node).isEditable();
        if (text && !node.isDisabled()) {
            found[0] = node;
        } else if (found[1] == null && (node instanceof ComboBox || node instanceof ChoiceBox)) {
            found[1] = node;
        }
        for (Node child : FxTree.children(node)) {
            findFields(child, found, depth + 1);
        }
    }

    // ---------------------------------------------------------------- answering

    Result handle(final Map<String, String> p) throws Exception {
        final String button = Text.isBlank(p.get("button")) ? null : p.get("button");
        final String text = p.get("text");
        final String path = Text.isBlank(p.get("path")) ? null : p.get("path");
        if (button == null && text == null && path == null) {
            throw new IllegalArgumentException("Say what to do: button (e.g. OK, Yes, Cancel, close), text for an "
                    + "input dialog, or path for a file chooser");
        }
        StringBuilder waited = new StringBuilder();
        final String[] said = new String[1];
        final Window dialog = FxSteps.whenUsable(null, p, waited, new Callable<Window>() {
            public Window call() throws Exception {
                Window window = find(p.get("ref"));
                said[0] = summary(window);
                if (!window.isShowing()) {
                    throw new NotReady(said[0] + " is not visible");
                }
                return window;
            }
        });
        if (path != null) {
            throw new IllegalArgumentException(said[0] + " has no file chooser; use text for input fields");
        }
        StringBuilder done = new StringBuilder("Answered ").append(said[0]);
        if (text != null) {
            Result typed = enter(dialog, said[0], text, p);
            if (typed.failed || !typed.settled) {
                return typed;
            }
            done.append(" with text ").append(Text.quote(text));
        }
        final String press = button == null ? "ok" : button;
        final ButtonBase target = FxThread.call(new Callable<ButtonBase>() {
            public ButtonBase call() {
                return button(dialog, press);
            }
        }, FxThread.CHECK_TIMEOUT_MS);
        List<Runnable> steps;
        if (target == null) {
            done.append(" by closing it");
            steps = new ArrayList<Runnable>();
            steps.add(new Runnable() {
                public void run() {
                    try {
                        Event.fireEvent(dialog, new WindowEvent(dialog, WindowEvent.WINDOW_CLOSE_REQUEST));
                    } catch (Throwable e) {
                        FxSteps.uncaught(e);
                    }
                }
            });
        } else {
            final Pointer.Aim aim = Pointer.at(target, null, null);
            final String[] name = new String[1];
            FxSteps.whenUsable(target, p, waited, new Callable<Object>() {
                public Object call() {
                    name[0] = FxSteps.describe(target);
                    return aim.spot();
                }
            });
            done.append(" by pressing ").append(name[0]);
            steps = Pointer.click(aim, 1, MouseButton.PRIMARY, Keys.Modifiers.NONE);
        }
        Result result = FxSteps.perform(waited.append(done).toString(), steps, 0);
        if (result.failed || !result.settled) {
            return result;
        }
        try {
            return FxThread.call(new Callable<Boolean>() {
                public Boolean call() {
                    return dialog.isShowing();
                }
            }, FxThread.CHECK_TIMEOUT_MS) ? new Result(result.message + "\nThe dialog is still open.", true) : result;
        } catch (Exception e) { // the answer may have ended the application
            return result;
        }
    }

    /** On the JavaFX thread: the dialog a ref is in, or the one in front. */
    private Window find(String ref) throws Exception {
        Object element = Text.isBlank(ref) ? null : locators.now(ref.trim());
        Native system = openNative();
        if (system != null) {
            refuseNative(system);
        }
        if (element instanceof Native) {
            throw new IllegalArgumentException("Unknown or disposed ref " + ref + "; take a new snapshot");
        }
        if (element == null) {
            Window window = current();
            if (window == null) {
                throw new NotReady("No dialog is open");
            }
            return window;
        }
        Node node = element instanceof MenuItem ? FxInternals.nodeOf((MenuItem) element)
                : element instanceof Node ? (Node) element : null;
        Window window = element instanceof Window ? (Window) element
                : element instanceof Scene ? ((Scene) element).getWindow()
                : node == null ? null : FxWindows.windowOf(node);
        if (window == null) {
            throw new IllegalArgumentException("Unknown or disposed ref " + ref + "; take a new snapshot");
        }
        window = FxWindows.base(window);
        if (!FxWindows.role(window).equals("dialog")) {
            throw new IllegalArgumentException(ref + " is not in a dialog; use click for other windows");
        }
        Window modal = FxWindows.blockerOf(window);
        if (modal != null) {
            throw new NotReady("blocked by modal dialog " + Text.quote(FxWindows.title(modal)), "; answer it first");
        }
        return window;
    }

    /** Types the answer into the dialog's field, or picks it in its box. */
    private static Result enter(final Window dialog, String summary, String text, Map<String, String> p)
            throws Exception {
        final Node field = FxThread.call(new Callable<Node>() {
            public Node call() {
                return inputField(root(dialog));
            }
        }, FxThread.CHECK_TIMEOUT_MS);
        if (field == null) {
            throw new IllegalArgumentException(summary + " has no input field");
        }
        // type_text and select_option want a ref, and only they look into this registry
        RefRegistry refs = new RefRegistry();
        Locators only = new Locators(refs, FxThread.UI, null);
        Map<String, String> params = new HashMap<String, String>();
        params.put("ref", refs.refFor(field));
        params.put("timeoutMs", p.get("timeoutMs"));
        boolean typed = Keys.inputOf(field) instanceof TextInputControl;
        params.put(typed ? "text" : "value", text);
        return typed ? new FxActions(only).type(params) : new FxItems(only).select(params);
    }
}
