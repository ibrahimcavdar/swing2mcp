package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SubScene;
import javafx.scene.control.DialogPane;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.stage.Modality;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * Which windows are open, which one blocks which, and where the user is. All on the JavaFX thread.
 *
 * <p>JavaFX has no question for "which dialog blocks this window", and lets input through that is sent to a
 * blocked one, so its rule is worked out here: an application modal stage blocks the windows that were open
 * when it was shown, a window modal one its owner and the owner's owners. Popups go with the window they
 * belong to.
 */
final class FxWindows {

    /** Owners of owners, parents of parents: never follow them for ever. */
    private static final int MAX_OWNERS = 20;
    private static final int MAX_DEPTH = 1000;

    /** The window an action last used. */
    private static WeakReference<Window> last = new WeakReference<Window>(null);

    private FxWindows() {
    }

    /** Windows that are showing, in the order they were shown, without popups and the inside of a JFXPanel. */
    static List<Window> stages() {
        List<Window> found = new ArrayList<Window>();
        for (Window window : showing()) {
            if (!(window instanceof PopupWindow)) {
                found.add(window);
            }
        }
        return found;
    }

    /** Popups of a window and of its popups (menus, lists of combo boxes...), without tooltips. */
    static List<PopupWindow> popups(Window owner) {
        List<PopupWindow> found = new ArrayList<PopupWindow>();
        for (Window window : showing()) {
            if (window instanceof PopupWindow && !(window instanceof Tooltip) && base(window) == owner) {
                found.add((PopupWindow) window);
            }
        }
        return found;
    }

    private static List<Window> showing() {
        List<Window> found = new ArrayList<Window>();
        for (Window window : FxInternals.windows()) {
            if (window.isShowing() && !FxInternals.isEmbedded(window) && window.getWidth() > 0
                    && window.getHeight() > 0) {
                found.add(window);
            }
        }
        return found;
    }

    /** The window a popup belongs to, over popups of popups; any other window itself. */
    static Window base(Window window) {
        Window at = window;
        for (int i = 0; i < MAX_OWNERS && at instanceof PopupWindow; i++) {
            Window owner = ((PopupWindow) at).getOwnerWindow();
            if (owner == null) {
                break;
            }
            at = owner;
        }
        return at;
    }

    static Window owner(Window window) {
        return window instanceof PopupWindow ? ((PopupWindow) window).getOwnerWindow()
                : window instanceof Stage ? ((Stage) window).getOwner() : null;
    }

    static String title(Window window) {
        String title = window instanceof Stage ? ((Stage) window).getTitle() : null;
        return title == null ? "" : title;
    }

    /** "frame", "dialog" or "window", as the Swing window a user would take it for. */
    static String role(Window window) {
        if (!(window instanceof Stage)) {
            return "window";
        }
        Stage stage = (Stage) window;
        if (stage.getModality() != Modality.NONE || stage.getOwner() != null || dialogPane(stage) != null) {
            return "dialog";
        }
        boolean bare = stage.getStyle() == StageStyle.UNDECORATED || stage.getStyle() == StageStyle.TRANSPARENT;
        return bare && title(stage).length() == 0 ? "window" : "frame";
    }

    /** The pane of a window that is a {@code Dialog} or {@code Alert}, or null. */
    static DialogPane dialogPane(Window window) {
        Parent root = window.getScene() == null ? null : window.getScene().getRoot();
        return root instanceof DialogPane ? (DialogPane) root : null;
    }

    // ---------------------------------------------------------------- modality

    static boolean isModal(Window window) {
        if (!(window instanceof Stage)) {
            return false;
        }
        Modality modality = ((Stage) window).getModality();
        // window modal without an owner blocks nothing
        return modality == Modality.APPLICATION_MODAL
                || modality == Modality.WINDOW_MODAL && ((Stage) window).getOwner() != null;
    }

    private static boolean blocks(Window modal, Window window, List<Window> stages) {
        if (modal == window || !isModal(modal)) {
            return false;
        }
        if (((Stage) modal).getModality() == Modality.APPLICATION_MODAL) {
            return stages.indexOf(window) < stages.indexOf(modal);
        }
        Window owner = owner(modal);
        for (int i = 0; i < MAX_OWNERS && owner != null; i++) {
            if (owner == window) {
                return true;
            }
            owner = owner(owner);
        }
        return false;
    }

    /** The modal dialog that keeps input from a window or popup (the newest if several), or null. */
    static Window blockerOf(Window window) {
        Window base = base(window);
        List<Window> stages = stages();
        Window found = null;
        for (Window candidate : stages) {
            if (blocks(candidate, base, stages)) {
                found = candidate;
            }
        }
        return found;
    }

    /** Modal dialogs a user can answer now: those that no other one blocks. */
    static List<Window> modals() {
        List<Window> found = new ArrayList<Window>();
        for (Window stage : stages()) {
            if (isModal(stage) && blockerOf(stage) == null) {
                found.add(stage);
            }
        }
        return found;
    }

    /** The modal dialog in front: the one with the focus, else the newest; null if none is open. */
    static Window modal() {
        Window found = null;
        for (Window modal : modals()) {
            if (modal.isFocused()) {
                return modal;
            }
            found = modal;
        }
        return found;
    }

    /** The windows a modal dialog blocks. */
    static List<Window> blockedBy(Window modal) {
        List<Window> stages = stages();
        List<Window> found = new ArrayList<Window>();
        for (Window stage : stages) {
            if (blocks(modal, stage, stages)) {
                found.add(stage);
            }
        }
        return found;
    }

    // ---------------------------------------------------------------- where the user is

    /** An action on window begins: what follows without a target (keys) goes there too. */
    static void noteWindow(Window window) {
        if (window != null) {
            last = new WeakReference<Window>(base(window));
        }
    }

    /** Where keys go now: the modal dialog, the window used last, the focused one, the newest; or null. */
    static Window targetWindow() {
        Window modal = modal();
        if (modal != null) {
            return modal;
        }
        List<Window> stages = stages();
        Window used = last.get();
        if (used != null && (stages.contains(used) || FxInternals.isEmbedded(used) && used.isShowing())) {
            return used;
        }
        Window focused = focused();
        return focused != null ? focused : stages.isEmpty() ? null : stages.get(stages.size() - 1);
    }

    static Window focused() {
        for (Window stage : stages()) {
            if (stage.isFocused()) {
                return stage;
            }
        }
        return null;
    }

    /** The node keys go to in {@link #targetWindow}, also while that window is inactive; or null. */
    static Node focusOwner() {
        Window window = targetWindow();
        Scene scene = window == null ? null : window.getScene();
        return scene == null ? null : scene.getFocusOwner();
    }

    // ---------------------------------------------------------------- nodes

    /** The window that an element is in, for one in a popup the window below; null if it is not shown. */
    static Window frameOf(Object element) {
        Node node = element instanceof MenuItem ? FxInternals.nodeOf((MenuItem) element)
                : element instanceof Node ? (Node) element : null;
        Window window = node != null ? windowOf(node) : element instanceof Scene ? ((Scene) element).getWindow()
                : element instanceof Window ? (Window) element : null;
        return window == null ? null : base(window);
    }

    static Window windowOf(Node node) {
        return node.getScene() == null ? null : node.getScene().getWindow();
    }

    /** What contains a node: its parent, or the SubScene whose root it is; null for the root of a window. */
    static Node container(Node node) {
        if (node.getParent() != null || node.getScene() == null || node.getScene().getRoot() == node) {
            return node.getParent();
        }
        return subSceneOf(node.getScene().getRoot(), node, 0);
    }

    /** Whether a node itself is there for the user, apart from what contains it. */
    static boolean isVisible(Node node) {
        return node.isVisible() && node.getOpacity() > 0;
    }

    /** Whether a node and everything that contains it is visible in an open window. */
    static boolean isShown(Node node) {
        Window window = windowOf(node);
        if (window == null || !window.isShowing()) {
            return false;
        }
        Node root = node.getScene().getRoot();
        Node at = node;
        for (int i = 0; i < MAX_DEPTH && at != null; i++) {
            if (!isVisible(at)) {
                return false;
            }
            if (at == root) {
                return true;
            }
            at = at.getParent() != null ? at.getParent() : subSceneOf(root, at, 0);
        }
        return false;
    }

    /** The SubScene whose root is given: public API leads only from a SubScene to its root. */
    private static SubScene subSceneOf(Node in, Node root, int depth) {
        if (depth > MAX_DEPTH) {
            return null;
        }
        if (in instanceof SubScene) {
            Node inner = ((SubScene) in).getRoot();
            return inner == root ? (SubScene) in : subSceneOf(inner, root, depth + 1);
        }
        if (in instanceof Parent) {
            for (Node child : ((Parent) in).getChildrenUnmodifiable()) {
                SubScene found = subSceneOf(child, root, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
