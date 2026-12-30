package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.NotReady;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.Stopped;

import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.PopupWindow;
import javafx.stage.Window;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * The mouse as the application sees it, sent to the scene as the window system would
 * ({@link FxInternals#mouse}). Three things a real mouse cannot avoid are kept here.
 *
 * <p>It is somewhere: every mouse action arrives at its point before it does anything else, and leaves the
 * scene it was in before.
 *
 * <p>It acts on a point of a scene, not on a node: JavaFX finds who gets it. So the point is looked at first,
 * with JavaFX's own picking: what is cut off or covered there cannot be clicked. An {@link Aim} finds the
 * point; it is asked while waiting and again right before the mouse is used, as the screen may have changed.
 *
 * <p>It has one owner: the clicks of two actions never add up to a double click, though JavaFX counts by time
 * and place and would take them for one.
 *
 * <p>Each event is a step of its own for {@link FxSteps#perform}. What a handler of the application throws
 * goes where it goes with a real mouse, to the thread's uncaught exception handler, and the next event is
 * still sent; none is sent to a window that was closed. No drag of the window system ever starts: every
 * event passes {@link FxDrags#guarded}.
 */
final class Pointer {

    /** Windows asks for a context menu when the button is released, other systems when it is pressed. */
    private static final boolean MENU_ON_RELEASE = System.getProperty("os.name", "").startsWith("Windows");
    /** Farther than any system's limit for the two presses of a double click. */
    private static final double AWAY = 12;
    private static final long MAX_DOUBLE_CLICK_NS = 5000000000L;
    private static final int MAX_DEPTH = 1000;

    /** The scene the mouse was last moved into. */
    private static WeakReference<Scene> in = new WeakReference<Scene>(null);
    private static WeakReference<Scene> pressedIn = new WeakReference<Scene>(null);
    private static Point2D pressedAt = Point2D.ZERO;
    private static long pressedNs;

    private Pointer() {
    }

    /** A point of a node, in the node's own coordinates, and what is there, for messages ("" if just the node). */
    static final class Spot {
        final Node node;
        final Point2D point;
        final String what;
        /** The row or item and the visible column, else -1. */
        final int row;
        final int col;

        Spot(Node node, Point2D point, String what) {
            this(node, point, what, -1, -1);
        }

        Spot(Node node, Point2D point, String what, int row, int col) {
            this.node = node;
            this.point = point;
            this.what = what;
            this.row = row;
            this.col = col;
        }

        /** The point in the scene that takes the mouse, also for a node inside a SubScene. */
        Point2D inScene() {
            return node.localToScene(point, true);
        }
    }

    /** Where an action needs the mouse. */
    interface Aim {
        /** On the JavaFX thread: throws {@link NotReady} while a user could not use the mouse there. */
        Spot spot();
    }

    /** The middle of a node, or the point x, y of it as its screenshot shows it. */
    static Aim at(final Node node, final Integer x, final Integer y) {
        return new Aim() {
            public Spot spot() {
                FxSteps.ensureUsable(node);
                if (x == null || y == null) {
                    return new Spot(node, middle(node), "");
                }
                Bounds box = node.localToParent(boundsOf(node));
                Point2D point = node.parentToLocal(box.getMinX() + x, box.getMinY() + y);
                if (x < 0 || y < 0 || x > box.getWidth() || y > box.getHeight() || point == null) {
                    throw cutOff(node);
                }
                ensureReachable(node, point, node);
                return new Spot(node, point, "");
            }
        };
    }

    /** A point of a window's content, the middle without x and y: whatever is there gets the mouse. */
    static Aim in(final Window window, final Integer x, final Integer y) {
        return new Aim() {
            public Spot spot() {
                Scene scene = window.getScene();
                if (!window.isShowing() || scene == null) {
                    throw new NotReady(FxSteps.describe(window) + " is not visible",
                            "; if it should be, take a new snapshot");
                }
                FxSteps.ensureNotBlocked(window);
                Point2D at = x == null || y == null ? new Point2D(scene.getWidth() / 2, scene.getHeight() / 2)
                        : new Point2D(x, y);
                if (at.getX() < 0 || at.getY() < 0 || at.getX() >= scene.getWidth()
                        || at.getY() >= scene.getHeight()) {
                    throw new NotReady(FxSteps.describe(window) + " is not in view at that point",
                            "; it is " + (int) scene.getWidth() + "x" + (int) scene.getHeight());
                }
                PopupWindow popup = popupOver(window, at);
                if (popup != null) {
                    throw covered(window, FxSteps.describe(popup), popup,
                            at.add(origin(window)).subtract(origin(popup)));
                }
                return new Spot(scene.getRoot(), scene.getRoot().sceneToLocal(at), "");
            }
        };
    }

    // ---------------------------------------------------------------- is it possible there

    /**
     * On the JavaFX thread: the middle of a node, in its own coordinates, {@link #ensureReachable reachable}.
     * Where the node has a hole there (letters, a ring), a point near it that the mouse can hit.
     */
    static Point2D middle(Node node) {
        Bounds bounds = boundsOf(node);
        Point2D middle = new Point2D((bounds.getMinX() + bounds.getMaxX()) / 2,
                (bounds.getMinY() + bounds.getMaxY()) / 2);
        Node hit = reach(node, middle, node);
        if (isInside(hit, node)) {
            return middle;
        }
        for (int ring = 1; ring <= 4; ring++) {
            for (int i = -ring; i <= ring; i++) {
                for (int j = -ring; j <= ring; j++) {
                    Point2D near = middle.add(bounds.getWidth() * i / 10, bounds.getHeight() * j / 10);
                    if (Math.max(Math.abs(i), Math.abs(j)) == ring && isInside(hit(node, near), node)) {
                        return near;
                    }
                }
            }
        }
        ensureTaken(node, hit, node);
        return middle; // nothing of it takes the mouse: what contains it does
    }

    /** The area of a node on screen; of a pane that its layout gave no room, the area of what sticks out of it. */
    static Bounds boundsOf(Node node) {
        Bounds bounds = node.getLayoutBounds();
        return bounds.getWidth() > 0 && bounds.getHeight() > 0 ? bounds : node.getBoundsInLocal();
    }

    /** Whether a node does something of its own when it is clicked. */
    static boolean takesClicks(Node node) {
        return node instanceof Control && !(node instanceof Label) && !(node instanceof ProgressIndicator)
                && !(node instanceof Separator) || FxSnapshot.isClickable(node);
    }

    /**
     * On the JavaFX thread: scrolls p of a node into view if it is not, and throws {@link NotReady} if the
     * mouse would still not reach it, or would reach something on top of it instead. named is what the
     * message calls the target: the table whose cell node is, else node itself.
     */
    static void ensureReachable(Node node, Point2D p, Node named) {
        ensureTaken(node, reach(node, p, named), named);
    }

    /**
     * What contains a label gets the click on it, but a button that lets the mouse through, or has a hole there,
     * was not clicked.
     */
    private static void ensureTaken(Node node, Node hit, Node named) {
        if (!isInside(hit, node) && takesClicks(node)) {
            throw new NotReady(FxSteps.describe(named) + " does not take the mouse at that point",
                    hit == null ? "" : "; the mouse would reach " + FxSteps.describe(hit) + " instead");
        }
    }

    /** What the mouse would hit at p of a node: a part of it, or what contains it, or null; see ensureReachable. */
    private static Node reach(Node node, Point2D p, Node named) {
        FxInternals.needInput();
        Bounds bounds = node.localToScene(boundsOf(node));
        if (bounds.getWidth() <= 0 || bounds.getHeight() <= 0) {
            throw new NotReady(FxSteps.describe(named) + " has no size on screen",
                    "; there is nothing a user could point at");
        }
        bringIntoView(node, p);
        if (isCutOff(node, p)) {
            throw cutOff(named);
        }
        Point2D at = node.localToScene(p, true);
        PopupWindow popup = popupOver(node.getScene().getWindow(), at);
        if (popup != null) {
            throw covered(named, FxSteps.describe(popup), popup,
                    at.add(origin(node.getScene().getWindow())).subtract(origin(popup)));
        }
        Node hit = FxInternals.pick(node.getScene(), at.getX(), at.getY());
        if (hit != null && !isInside(hit, node) && !isInside(node, hit)) {
            throw covered(named, FxSteps.describe(cover(hit, node)), node.getScene().getWindow(), at);
        }
        return hit;
    }

    private static NotReady cutOff(Node node) {
        return new NotReady(FxSteps.describe(node) + " is not in view at that point",
                "; what contains it cuts it off there");
    }

    private static NotReady covered(Object node, String cover, Window window, Point2D at) {
        return new NotReady(FxSteps.describe(node) + " is covered by " + cover + " at that point",
                "; the mouse would reach that instead. To use the mouse on what is on top, give "
                        + FxSteps.describe(window) + " with x=" + Math.round(at.getX()) + " and y="
                        + Math.round(at.getY()));
    }

    private static Node hit(Node node, Point2D p) {
        Point2D at = node.localToScene(p, true);
        return FxInternals.pick(node.getScene(), at.getX(), at.getY());
    }

    /** What to call the thing on top: the control the mouse would hit, or the pane that lies over the node. */
    private static Node cover(Node hit, Node node) {
        Node at = hit;
        for (int i = 0; i < MAX_DEPTH; i++) {
            Node parent = FxWindows.container(at);
            if (at instanceof Control && !(at instanceof Label) || parent == null || isInside(node, parent)) {
                return at;
            }
            at = parent;
        }
        return at;
    }

    /**
     * What lies over a node and all around it, as a "please wait" layer does; or null. Unlike a click, keys
     * would reach a node under it, but not those of a user, who cannot get there.
     */
    static Node overlay(Node node) {
        Bounds bounds = boundsOf(node);
        Point2D middle = new Point2D((bounds.getMinX() + bounds.getMaxX()) / 2,
                (bounds.getMinY() + bounds.getMaxY()) / 2);
        if (bounds.getWidth() <= 0 || bounds.getHeight() <= 0 || isCutOff(node, middle)) {
            return null;
        }
        Node at = hit(node, middle);
        if (at == null || isInside(at, node) || isInside(node, at)) {
            return null;
        }
        for (int i = 0; i < MAX_DEPTH; i++) {
            Node parent = FxWindows.container(at);
            if (parent == null || isInside(node, parent)) {
                break;
            }
            at = parent;
        }
        return at.localToScene(at.getLayoutBounds(), true).contains(node.localToScene(bounds, true)) ? at : null;
    }

    static boolean isInside(Node node, Node container) {
        Node at = node;
        for (int i = 0; i < MAX_DEPTH && at != null; i++) {
            if (at == container) {
                return true;
            }
            at = FxWindows.container(at);
        }
        return false;
    }

    /** The popup of the same window that lies over a point of a window or popup, or null. */
    private static PopupWindow popupOver(Window window, Point2D at) {
        Point2D onScreen = at.add(origin(window));
        PopupWindow found = null;
        boolean above = !(window instanceof PopupWindow);
        for (Window other : FxInternals.windows()) {
            if (other == window) {
                above = true; // later ones are on top
            } else if (above && other instanceof PopupWindow && !(other instanceof Tooltip) && other.isShowing()
                    && FxWindows.base(other) == FxWindows.base(window) && FxInternals.hasPeer(other.getScene())) {
                Point2D inside = onScreen.subtract(origin(other));
                if (inside.getX() >= 0 && inside.getY() >= 0 && inside.getX() < other.getScene().getWidth()
                        && inside.getY() < other.getScene().getHeight()
                        && FxInternals.pick(other.getScene(), inside.getX(), inside.getY()) != null) {
                    found = (PopupWindow) other;
                }
            }
        }
        return found;
    }

    /** Where a window's scene begins on screen. */
    static Point2D origin(Window window) {
        return new Point2D(window.getX() + window.getScene().getX(), window.getY() + window.getScene().getY());
    }

    /** Whether p of a node lies outside its scene or outside what one of its containers lets through. */
    static boolean isCutOff(Node node, Point2D p) {
        Point2D at = node.localToScene(p, true);
        Scene scene = node.getScene();
        if (at.getX() < 0 || at.getY() < 0 || at.getX() >= scene.getWidth() || at.getY() >= scene.getHeight()) {
            return true;
        }
        Node container = node;
        for (int i = 0; i < MAX_DEPTH && container != null; i++) {
            Node clip = container.getClip();
            if (clip != null) {
                Point2D inside = container.sceneToLocal(at, true);
                inside = inside == null ? null : clip.parentToLocal(inside);
                if (inside == null || !clip.contains(inside)) {
                    return true;
                }
            }
            container = FxWindows.container(container);
        }
        return false;
    }

    /** Scrolls every scroll pane around a node, from the inside out, as little as needed to show p. */
    private static void bringIntoView(Node node, Point2D p) {
        if (!isCutOff(node, p)) {
            return;
        }
        Node at = FxWindows.container(node);
        for (int i = 0; i < MAX_DEPTH && at != null; i++) {
            if (at instanceof ScrollPane) {
                ScrollPane pane = (ScrollPane) at;
                Node content = pane.getContent();
                if (content != null && isInside(node, content)) {
                    Point2D inside = content.sceneToLocal(node.localToScene(p, true), true);
                    Bounds all = content.getLayoutBounds();
                    Bounds view = pane.getViewportBounds();
                    if (!pane.hvalueProperty().isBound()) {
                        pane.setHvalue(scrolled(pane.getHvalue(), pane.getHmin(), pane.getHmax(), all.getWidth(),
                                view.getWidth(), inside.getX() - all.getMinX()));
                    }
                    if (!pane.vvalueProperty().isBound()) {
                        pane.setVvalue(scrolled(pane.getVvalue(), pane.getVmin(), pane.getVmax(), all.getHeight(),
                                view.getHeight(), inside.getY() - all.getMinY()));
                    }
                    pane.layout();
                }
            }
            at = FxWindows.container(at);
        }
    }

    /** The value of a scroll pane at which a point of its content, and a little around it, is in view. */
    private static double scrolled(double value, double min, double max, double content, double view, double at) {
        double hidden = content - view;
        if (hidden <= 0 || max <= min) {
            return value;
        }
        double offset = (value - min) / (max - min) * hidden;
        double around = Math.min(12, view / 2);
        if (at - around < offset) {
            offset = at - around;
        } else if (at + around > offset + view) {
            offset = at + around - view;
        }
        return min + (max - min) * Math.max(0, Math.min(hidden, offset)) / hidden;
    }

    // ---------------------------------------------------------------- using it

    /** The place the steps of one action work at, from the arrival on. */
    private static final class Place {
        Scene scene;
        Point2D at;
        boolean skip;
        Stopped stopped;

        boolean isGone() {
            return skip || !FxInternals.hasPeer(scene);
        }
    }

    /** The steps of a click with count presses where aim says. */
    static List<Runnable> click(Aim aim, int count, MouseButton button, Keys.Modifiers held) {
        return click(aim, count, button, held, null);
    }

    /** As {@link #click}; with when, nothing is done unless it returns true right before the mouse would move. */
    static List<Runnable> click(final Aim aim, final int count, final MouseButton button, final Keys.Modifiers held,
                                final Callable<Boolean> when) {
        final Place place = new Place();
        List<Runnable> steps = new ArrayList<Runnable>();
        steps.add(new Runnable() {
            public void run() {
                try {
                    place.skip = when != null && !when.call();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                if (!place.skip) {
                    arrive(aim, place, held);
                }
            }
        });
        if (count > 0) {
            steps.add(new Runnable() {
                public void run() {
                    press(place, 1, count, button, held);
                }
            });
        }
        for (int i = 1; i <= count; i++) {
            final int n = i;
            steps.add(new Runnable() {
                public void run() {
                    if (place.stopped != null) {
                        throw place.stopped;
                    }
                    if (n < count && !place.isGone()) {
                        // Queued before the release is handled, as the window system does it: JavaFX counts the
                        // presses by time, and the application may be busy with the first click for long.
                        FxThread.post(new Runnable() {
                            public void run() {
                                press(place, n + 1, count, button, held);
                            }
                        });
                    }
                    send(place, MouseEvent.MOUSE_RELEASED, button, held, false);
                }
            });
            if (button == MouseButton.SECONDARY && n == count && MENU_ON_RELEASE) {
                steps.add(menuRequest(place));
            }
        }
        return steps;
    }

    private static void press(Place place, int n, int count, MouseButton button, Keys.Modifiers held) {
        if (place.isGone()) {
            return;
        }
        Window modal = n == 1 ? null : FxWindows.blockerOf(place.scene.getWindow());
        if (modal != null) {
            place.stopped = new Stopped("Stopped after " + (n - 1) + " of " + count + " clicks: modal dialog "
                    + Text.quote(FxWindows.title(modal)) + " opened.");
            return;
        }
        Keys.focus(place.scene);
        if (place.isGone()) {
            return; // whoever lost the focus closed it
        }
        pressedIn = new WeakReference<Scene>(place.scene);
        pressedAt = place.at;
        pressedNs = System.nanoTime();
        send(place, MouseEvent.MOUSE_PRESSED, button, held, true);
        if (button == MouseButton.SECONDARY && n == 1 && !MENU_ON_RELEASE) {
            menuRequest(place).run();
        }
    }

    private static Runnable menuRequest(final Place place) {
        return new Runnable() {
            public void run() {
                if (!place.isGone()) {
                    try {
                        Point2D screen = place.at.add(origin(place.scene.getWindow()));
                        FxInternals.menu(place.scene, place.at.getX(), place.at.getY(), screen.getX(), screen.getY(),
                                false);
                    } catch (Throwable e) {
                        FxSteps.uncaught(e);
                    }
                }
            }
        };
    }

    /** The steps that move the mouse to a place and turn the wheel there by notches; positive is down. */
    static List<Runnable> hover(final Aim aim, final int notches, final Keys.Modifiers held) {
        final Place place = new Place();
        List<Runnable> steps = new ArrayList<Runnable>();
        steps.add(new Runnable() {
            public void run() {
                arrive(aim, place, held);
            }
        });
        for (int i = 0; i < Math.abs(notches); i++) {
            steps.add(new Runnable() {
                public void run() {
                    if (!place.isGone()) {
                        try {
                            Point2D screen = place.at.add(origin(place.scene.getWindow()));
                            FxInternals.scroll(place.scene, 0, notches > 0 ? -1 : 1, place.at.getX(), place.at.getY(),
                                    screen.getX(), screen.getY(), held.shift, held.ctrl, held.alt, held.meta);
                        } catch (Throwable e) {
                            FxSteps.uncaught(e);
                        }
                    }
                }
            });
        }
        return steps;
    }

    private static void arrive(Aim aim, Place place, Keys.Modifiers held) {
        Spot spot;
        try {
            spot = aim.spot();
        } catch (IllegalArgumentException e) {
            // it could be used a moment ago
            throw new Stopped("Did not use the mouse: " + e.getMessage()
                    + (e instanceof NotReady ? ((NotReady) e).hint : "") + ".");
        }
        place.scene = spot.node.getScene();
        place.at = spot.inScene();
        FxWindows.noteWindow(place.scene.getWindow());

        Scene before = in.get();
        if (before != place.scene) {
            if (before != null && FxInternals.hasPeer(before)) {
                leave(before, held);
            }
        } else if (pressedIn.get() == place.scene && System.nanoTime() - pressedNs < MAX_DOUBLE_CLICK_NS
                && place.at.distance(pressedAt) <= 2 * AWAY) {
            moveAway(place, held);
        }
        in = new WeakReference<Scene>(place.scene);
        send(place, MouseEvent.MOUSE_ENTERED, MouseButton.NONE, held, false);
        send(place, MouseEvent.MOUSE_MOVED, MouseButton.NONE, held, false);
    }

    private static void leave(Scene scene, Keys.Modifiers held) {
        send(scene, new Point2D(-1, -1), MouseEvent.MOUSE_EXITED, MouseButton.NONE, held, false);
    }

    /** So far from the last press that JavaFX starts to count anew; within the same node if possible. */
    private static void moveAway(Place place, Keys.Modifiers held) {
        double x = pressedAt.getX();
        double y = pressedAt.getY();
        Node here = FxInternals.pick(place.scene, place.at.getX(), place.at.getY());
        for (int[] to : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            Point2D away = new Point2D(x + to[0] * AWAY, y + to[1] * AWAY);
            if (here != null && FxInternals.pick(place.scene, away.getX(), away.getY()) == here) {
                send(place.scene, away, MouseEvent.MOUSE_MOVED, MouseButton.NONE, held, false);
                return;
            }
        }
        leave(place.scene, held);
    }

    private static void send(Place place, EventType<MouseEvent> type, MouseButton button, Keys.Modifiers held,
                             boolean down) {
        if (!place.isGone()) {
            send(place.scene, place.at, type, button, held, down);
        }
    }

    /** On the JavaFX thread: the only way a mouse event leaves here. */
    static void send(final Scene scene, final Point2D at, final EventType<MouseEvent> type, final MouseButton button,
                     final Keys.Modifiers held, final boolean down) {
        final Point2D screen = at.add(origin(scene.getWindow()));
        FxDrags.guarded(scene, type, new Runnable() {
            public void run() {
                try {
                    FxInternals.mouse(scene, type, at.getX(), at.getY(), screen.getX(), screen.getY(), button,
                            held.shift, held.ctrl, held.alt, held.meta, down && button == MouseButton.PRIMARY,
                            down && button == MouseButton.MIDDLE, down && button == MouseButton.SECONDARY);
                } catch (Throwable e) {
                    FxSteps.uncaught(e);
                }
            }
        });
    }
}
