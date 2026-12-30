package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Toolkit;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.NotReady;

import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SubScene;
import javafx.scene.control.MenuItem;
import javafx.stage.Window;

import java.awt.EventQueue;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The border between JavaFX and Swing inside one window: the scene of a JFXPanel, which a Swing window shows,
 * and the content of a SwingNode, which is Swing's.
 *
 * <p>A user gets at such content only through what shows it. So before an action the other toolkit is asked
 * whether its component can take input at that place, and gives it the keyboard focus; the content then has it
 * as after a real click. The question is asked from the request thread: neither UI thread waits for the other.
 */
final class FxEmbedding {

    private static final long PAINT_TIMEOUT_MS = 1000;
    private static final int MAX_DEPTH = 500;

    private static volatile Toolkit.Hosts hosts;

    private FxEmbedding() {
    }

    static void hosts(Toolkit.Hosts of) {
        hosts = of;
    }

    // ---------------------------------------------------------------- JavaFX inside Swing

    /**
     * Request threads only: for a node inside a JFXPanel, throws {@link NotReady} while the panel cannot take
     * input. Call it before the check on the JavaFX thread; the two threads must not wait for each other.
     */
    static void checkHost(Node node, long timeoutMs) throws Exception {
        Window window = FxWindows.windowOf(node);
        if (window != null && FxInternals.isEmbedded(window)) {
            hosts.check(node.getScene(), timeoutMs);
        }
    }

    /** Whether there are Swing windows too, which no JavaFX dialog blocks. */
    static boolean isShared() {
        return hosts != null && hosts.shared();
    }

    /** Request threads only: what has the keyboard inside the Swing content of a SwingNode, or null. */
    static String focusIn(Object swing) {
        return hosts.focusIn(swing);
    }

    /**
     * Request threads only, before an action on element: if a Swing window shows it, waits until a user could use
     * it there, and with focus gives it the keyboard. Returns the note about the wait, or "". mouse tells that
     * the action uses the mouse where p says.
     *
     * <p>A stage with Swing content needs no such question: a modal Swing dialog blocks that content, but the
     * window system keeps the stage enabled.
     */
    static String enter(final Object element, final Map<String, String> p, final boolean mouse, final boolean focus)
            throws Exception {
        final Window window = element instanceof MenuItem ? null : FxWindows.frameOf(element);
        final Scene scene = window == null ? null : window.getScene();
        if (scene == null || !FxInternals.isEmbedded(window)) {
            return "";
        }
        final Pointer.Aim aim = mouse && element instanceof Node ? FxActions.aim(element, p) : null;
        StringBuilder waited = new StringBuilder();
        Waiting.whenUsable(new Waiting.UiThread() {
            public <T> T call(Callable<T> check, long timeoutMs) throws Exception {
                return check.call();
            }
        }, p, waited, new Callable<Object>() {
            public Object call() throws Exception {
                hosts.check(scene, FxThread.CHECK_TIMEOUT_MS);
                hosts.enter(scene, aim == null ? null : point(aim), focus, FxThread.CHECK_TIMEOUT_MS);
                return null;
            }
        });
        return waited.toString();
    }

    /** The result of the action, after the note of {@link #enter}. */
    static Result with(String waited, Result result) {
        return waited.length() == 0 ? result : new Result(waited + result.message, result.settled, result.failed);
    }

    private static int[] point(final Pointer.Aim aim) throws Exception {
        return FxThread.call(new Callable<int[]>() {
            public int[] call() {
                Point2D at = aim.spot().inScene();
                return new int[]{(int) Math.round(at.getX()), (int) Math.round(at.getY())};
            }
        }, FxThread.CHECK_TIMEOUT_MS);
    }

    /** Adds the Swing content of every SwingNode in node. */
    private static void swingIn(Node node, int depth, List<java.awt.Component> found) {
        if (depth > MAX_DEPTH) {
            return;
        }
        if (FxInternals.isSwingNode(node)) {
            Object content = FxInternals.swingContent(node);
            if (content != null) {
                found.add((java.awt.Component) content);
            }
        } else if (node instanceof SubScene) {
            swingIn(((SubScene) node).getRoot(), depth + 1, found);
        } else if (node instanceof Parent) {
            for (Node child : ((Parent) node).getChildrenUnmodifiable()) {
                swingIn(child, depth + 1, found);
            }
        }
    }

    // ---------------------------------------------------------------- Swing inside JavaFX

    /**
     * Request threads only, before an image is drawn: JavaFX keeps of Swing content what Swing painted last,
     * which can be only a part of it. So Swing paints all of it again.
     */
    static void repaint() throws Exception {
        final List<java.awt.Component> shown = new ArrayList<java.awt.Component>();
        try {
            shown.addAll(FxThread.call(new Callable<List<java.awt.Component>>() {
                public List<java.awt.Component> call() {
                    List<java.awt.Component> found = new ArrayList<java.awt.Component>();
                    for (Window window : FxInternals.windows()) {
                        if (window.getScene() != null) {
                            swingIn(window.getScene().getRoot(), 0, found);
                        }
                    }
                    return found;
                }
            }, FxThread.CHECK_TIMEOUT_MS));
        } catch (Waiting.BusyException e) {
            return; // drawing the image waits for it, and says so
        }
        if (shown.isEmpty()) {
            return;
        }
        final CountDownLatch painted = new CountDownLatch(1);
        EventQueue.invokeLater(new Runnable() {
            public void run() {
                for (java.awt.Component content : shown) {
                    content.repaint();
                }
                EventQueue.invokeLater(new Runnable() { // the painting is a task of its own, queued before this one
                    public void run() {
                        painted.countDown();
                    }
                });
            }
        });
        if (painted.await(PAINT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) { // else Swing is busy: as JavaFX has it
            FxThread.pulse(PAINT_TIMEOUT_MS);
        }
    }

    /** On the JavaFX thread: {@link Toolkit#checkHost}. */
    static void check(Object content) {
        if (content instanceof java.awt.Component) {
            FxSteps.ensureUsable(host((java.awt.Component) content));
        }
    }

    /** Request threads only: {@link Toolkit#enterHost}. */
    static void enterHost(final Object content, final int[] at, final boolean focus, long timeoutMs) throws Exception {
        if (!(content instanceof java.awt.Component)) {
            return;
        }
        final Node node = FxThread.call(new Callable<Node>() {
            public Node call() {
                Node host = host((java.awt.Component) content);
                FxSteps.ensureUsable(host);
                if (at != null) {
                    Pointer.ensureReachable(host, new Point2D(at[0], at[1]), host);
                }
                if (focus) {
                    Keys.requestFocus(host);
                }
                return host;
            }
        }, timeoutMs);
        if (focus) {
            FxThread.call(new Callable<Object>() {
                public Object call() {
                    if (!Keys.hasFocus(node)) {
                        throw new IllegalArgumentException(Keys.focusRefused(node, true) + ".");
                    }
                    return null;
                }
            }, timeoutMs);
        }
    }

    /** The SwingNode that shows a Swing component. */
    private static Node host(java.awt.Component content) {
        java.awt.Component top = top(content);
        for (Window window : FxInternals.windows()) {
            Node host = window.getScene() == null ? null : host(top, window.getScene().getRoot(), 0);
            if (host != null) {
                return host;
            }
        }
        throw new NotReady("the JavaFX window or pane that shows it is not visible",
                "; if it should be, take a new snapshot");
    }

    /** Compared by the frame around the content: open menus and lists are in it too, but not in the content. */
    private static Node host(java.awt.Component top, Node in, int depth) {
        if (depth > MAX_DEPTH) {
            return null;
        }
        if (FxInternals.isSwingNode(in)) {
            Object shown = FxInternals.swingContent(in);
            return shown != null && top((java.awt.Component) shown) == top ? in : null;
        }
        if (in instanceof SubScene) {
            return host(top, ((SubScene) in).getRoot(), depth + 1);
        }
        if (in instanceof Parent) {
            for (Node child : ((Parent) in).getChildrenUnmodifiable()) {
                Node host = host(top, child, depth + 1);
                if (host != null) {
                    return host;
                }
            }
        }
        return null;
    }

    private static java.awt.Component top(java.awt.Component c) {
        java.awt.Component at = c;
        for (int i = 0; i < MAX_DEPTH && at.getParent() != null; i++) {
            at = at.getParent();
        }
        return at;
    }
}
