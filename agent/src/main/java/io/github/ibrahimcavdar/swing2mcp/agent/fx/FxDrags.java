package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Args;
import io.github.ibrahimcavdar.swing2mcp.agent.Locators;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.NotReady;

import javafx.beans.property.ObjectProperty;
import javafx.event.Event;
import javafx.event.EventDispatchChain;
import javafx.event.EventDispatcher;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.Slider;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.scene.input.DataFormat;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.stage.Window;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;

/**
 * Dragging with the mouse: press, a series of moves and a release, sent as {@link Pointer} sends everything.
 * What becomes of it is the application's choice, as with a real mouse, and is known only once JavaFX has told
 * it "drag detected":
 * <ul>
 * <li>nothing special: the node under the press gets all the moves. Pans maps, moves sliders, dividers, table
 * columns. A "full" drag (startFullDrag) is this too: JavaFX then tells the nodes on the way.</li>
 * <li>drag and drop (startDragAndDrop): from there on a real mouse would belong to the window system. Here it
 * never gets there ({@link #guarded}): the scenes on the way are told by {@link FxDragsInternals} what the
 * window system would tell them, so drag-over, drop and dragDone run in the application's handlers with real
 * picking, and nothing leaves the JVM.</li>
 * </ul>
 * mode=mouse and mode=transfer insist on one of the two; mode=os uses the real mouse ({@link FxDragsOs}).
 */
final class FxDrags {

    private static final int DEFAULT_DURATION_MS = 300;
    /** Far enough for JavaFX to detect a drag. */
    private static final double DETECTED = 12;

    private final Locators locators;

    FxDrags(Locators locators) {
        this.locators = locators;
    }

    /** Where a drag starts and ends, and how it goes; from the press on only used on the JavaFX thread. */
    static final class Plan {
        Node source;
        Node target;
        Pointer.Aim from;
        Pointer.Aim to;
        /** What from and to answered last. */
        Pointer.Spot start;
        Pointer.Spot end;
        String mode;
        String route;
        String sourceName;
        String targetName;
        boolean onHeader;
        String stateBefore;
        Point2D placeBefore;
        BufferedImage pictureBefore;

        MouseButton button;
        Keys.Modifiers held;
        /** What is held at the press: a drag source of the application's would take Ctrl for a second selection. */
        Keys.Modifiers heldAtPress;
        TransferMode action;
        /** The way to the end may need scrolling, which must not happen before the drag has begun. */
        boolean mayScroll;
        int moves;

        Scene scene;
        Point2D first;
        Point2D last;
        Point2D at;
        int done;
        boolean over;
        Flight flight;
        /** Why the drag ended early; the result is an error then. */
        String problem;
    }

    Result drag(final Map<String, String> p) throws Exception {
        final Node source = resolve(p, "ref");
        final Node target = Text.isBlank(p.get("toRef")) ? null : resolve(p, "toRef");
        final Integer dx = Args.optInt(p, "dx");
        final Integer dy = Args.optInt(p, "dy");
        final boolean toPart = !Text.isBlank(p.get("toValue")) || p.get("toRow") != null || p.get("toX") != null;
        if (target == null && dx == null && dy == null && !toPart) {
            throw new IllegalArgumentException("Say where to drag to: toRef (with toValue, toRow or toX/toY), or dx/dy");
        }
        final String mode = Text.isBlank(p.get("mode")) ? "auto" : p.get("mode").trim().toLowerCase(Locale.ROOT);
        if (!Arrays.asList("auto", "mouse", "transfer", "os").contains(mode)) {
            throw new IllegalArgumentException("mode must be auto (default), mouse, transfer or os");
        }
        final Plan plan = new Plan();
        plan.mode = mode;
        plan.source = source;
        plan.target = target != null ? target : source;
        plan.button = FxActions.button(p.get("button"));
        plan.held = Keys.Modifiers.parse(p.get("modifiers"));
        plan.action = action(p.get("action"));
        plan.onHeader = "true".equalsIgnoreCase(p.get("header"));
        plan.from = new Pointer.Aim() {
            public Pointer.Spot spot() {
                plan.start = sourceSpot(source, p);
                plan.scene = source.getScene();
                return plan.start;
            }
        };
        plan.to = new Pointer.Aim() {
            public Pointer.Spot spot() {
                return targetSpot(plan, p, dx, dy);
            }
        };
        final StringBuilder waited = new StringBuilder();
        double distance = FxSteps.whenUsable(source, p, waited, new Callable<Double>() {
            public Double call() {
                // from last: both may have to be scrolled into view, and the drag begins there
                plan.from.spot();
                FxSteps.ensureUsable(plan.target);
                plan.end = plan.to.spot();
                Point2D to = onScreen(plan.end);
                plan.from.spot();
                notSwing(plan.start);
                notSwing(plan.end);
                plan.sourceName = FxSteps.describe(source);
                plan.targetName = FxSteps.describe(plan.target);
                plan.route = route(plan);
                plan.stateBefore = state(source, plan.onHeader);
                plan.placeBefore = place(source);
                plan.pictureBefore = pictured(source) ? FxScreenshots.render(source) : null;
                plan.mayScroll = plan.target != source || plan.end.row >= 0 || plan.end.col >= 0;
                plan.last = plan.start.inScene().add(to).subtract(onScreen(plan.start));
                plan.heldAtPress = isDragSource(plan.start.node) ? Keys.Modifiers.NONE : plan.held;
                return onScreen(plan.start).distance(to);
            }
        });
        if (target != null && target != source) {
            FxEmbedding.checkHost(target, FxThread.CHECK_TIMEOUT_MS);
        }
        if (mode.equals("os")) {
            return FxDragsOs.drag(plan, p, waited + "Dragged " + plan.route
                    + " with the real mouse (operating system)");
        }
        if (FxDragsInternals.missing() != null) {
            throw new IllegalArgumentException("Dragging is not possible with this version of JavaFX ("
                    + System.getProperty("javafx.runtime.version", "unknown") + "), which lacks "
                    + FxDragsInternals.missing() + ": the operating system's drag and drop could start and could "
                    + "not be stopped. Use what the application offers instead, e.g. keys or a menu.");
        }
        Integer steps = Args.optInt(p, "steps");
        plan.moves = Math.max(1, Math.min(200, steps != null ? steps
                : (int) Math.max(4, Math.min(30, distance / 12))));
        Integer duration = Args.optInt(p, "durationMs");
        int durationMs = Math.max(0, Math.min(10000, duration != null ? duration : DEFAULT_DURATION_MS));

        Result result = FxSteps.perform("", steps(plan), durationMs / (plan.moves + 2));
        return report(plan, waited.toString(), result, distance);
    }

    private Node resolve(Map<String, String> p, String key) throws Exception {
        Object element = FxSteps.resolve(locators, p, key);
        if (element instanceof Window) {
            element = ((Window) element).getScene();
        }
        if (element instanceof Scene) {
            element = ((Scene) element).getRoot();
        }
        if (!(element instanceof Node)) {
            throw new IllegalArgumentException(element == null ? p.get(key).trim() + " shows nothing"
                    : FxSteps.describe(element) + " cannot be dragged by itself; use what contains it");
        }
        return (Node) element;
    }

    private static TransferMode action(String name) {
        if (Text.isBlank(name)) {
            return null;
        }
        String action = name.trim().toLowerCase(Locale.ROOT);
        if (!action.equals("move") && !action.equals("copy") && !action.equals("link")) {
            throw new IllegalArgumentException("action must be move, copy or link");
        }
        return TransferMode.valueOf(action.toUpperCase(Locale.ROOT));
    }

    private static String route(Plan plan) {
        String to = plan.end.what.startsWith(" by ") ? plan.end.what : " to" + plan.end.what;
        if (plan.target == plan.source) {
            return "in " + plan.sourceName + " from" + plan.start.what + to;
        }
        return "from " + plan.sourceName + plan.start.what + " to " + plan.targetName + plan.end.what;
    }

    /** Swing content starts Swing's own drags, on its own thread, where nothing here could stop them. */
    private static void notSwing(Pointer.Spot spot) {
        Point2D at = spot.inScene();
        Node hit = FxInternals.pick(spot.node.getScene(), at.getX(), at.getY());
        if (hit != null && FxInternals.isSwingNode(hit)) {
            throw new IllegalArgumentException("There is Swing content at" + spot.what + ". Give the Swing component "
                    + "inside it as ref; a drag from JavaFX into Swing content, or back, cannot be done.");
        }
    }

    // ---------------------------------------------------------------- where

    /** The start point: an item, the thumb of a slider, a split pane's divider, x/y, or the center. */
    private static Pointer.Spot sourceSpot(Node node, Map<String, String> p) {
        FxSteps.ensureUsable(node);
        Integer x = Args.optInt(p, "x");
        Integer y = Args.optInt(p, "y");
        if (x != null && y != null) {
            return named(Pointer.at(node, x, y).spot(), " " + x + "," + y);
        }
        Pointer.Spot item = FxItems.spot(node, p, null);
        if (item != null) {
            if (item.row >= 0 && Text.isBlank(p.get("col")) && Text.isBlank(p.get("value"))) {
                item = besideControls(node, p, item);
            }
            return edge(node, item, p.get("edge"));
        }
        if (node instanceof Slider) {
            Node thumb = part((Slider) node, "thumb", 0);
            if (thumb != null) {
                return reachable(node, thumb, center(thumb), " its thumb (" + state(node, false) + ")");
            }
        }
        if (node instanceof SplitPane) {
            Integer index = Args.optInt(p, "row");
            List<Node> dividers = dividers((SplitPane) node);
            if (!dividers.isEmpty()) {
                int i = index == null ? 0 : index;
                Args.checkIndex(i, dividers.size(), "row");
                return reachable(node, dividers.get(i), center(dividers.get(i)), dividers.size() == 1
                        ? " its divider (at " + dividerAt((SplitPane) node, i) + ")" : " its divider " + i + " of "
                        + dividers.size() + " (at " + dividerAt((SplitPane) node, i) + "; row picks another)");
            }
        }
        return named(Pointer.at(node, null, null).spot(), " its center");
    }

    private static Pointer.Spot named(Pointer.Spot spot, String what) {
        return new Pointer.Spot(spot.node, spot.point, what, spot.row, spot.col);
    }

    private static Pointer.Spot reachable(Node named, Node node, Point2D point, String what) {
        Pointer.ensureReachable(node, point, named);
        return new Pointer.Spot(node, point, what);
    }

    private static Point2D center(Node node) {
        Bounds b = node.getLayoutBounds();
        return new Point2D((b.getMinX() + b.getMaxX()) / 2, (b.getMinY() + b.getMaxY()) / 2);
    }

    /** A row without a column: not in a cell with a check box or button, which would take the press. */
    private static Pointer.Spot besideControls(Node table, Map<String, String> p, Pointer.Spot spot) {
        if (!(table instanceof TableView || table instanceof TreeTableView)) {
            return spot;
        }
        Map<String, String> params = new HashMap<String, String>(p);
        for (int col = 0; col < FxItems.columns((Control) table).size(); col++) {
            params.put("col", String.valueOf(col));
            Pointer.Spot at = FxItems.spot(table, params, null);
            Node graphic = at.node instanceof Labeled ? ((Labeled) at.node).getGraphic() : null;
            if (!(graphic instanceof Control) || graphic instanceof javafx.scene.control.Label) {
                return at;
            }
        }
        return spot;
    }

    /** edge=left/right/top/bottom: the edge of the cell or header column instead of its text (e.g. to resize a column). */
    private static Pointer.Spot edge(Node control, Pointer.Spot spot, String edge) {
        if (Text.isBlank(edge)) {
            Pointer.ensureReachable(spot.node, spot.point, control);
            return spot;
        }
        Bounds r = spot.node.getLayoutBounds();
        double x = spot.point.getX();
        double y = spot.point.getY();
        String e = edge.trim().toLowerCase(Locale.ROOT);
        if (e.equals("right")) {
            x = r.getMaxX() - 1;
        } else if (e.equals("left")) {
            x = r.getMinX() + 1;
        } else if (e.equals("bottom")) {
            y = r.getMaxY() - 1;
        } else if (e.equals("top")) {
            y = r.getMinY() + 1;
        } else {
            throw new IllegalArgumentException("edge must be left, right, top or bottom");
        }
        // what lies over the edges of column headers and resizes them is a part of the table
        Point2D at = control.sceneToLocal(spot.node.localToScene(x, y), true);
        Pointer.ensureReachable(control, at, control);
        return new Pointer.Spot(control, at, spot.what + " (" + e + " edge)", spot.row, spot.col);
    }

    /**
     * The end point: dx/dy from the start, toX/toY, a slider value or divider location (toValue), an item
     * (toValue/toRow/toCol, at=before/on/after), or the center.
     */
    private static Pointer.Spot targetSpot(Plan plan, Map<String, String> p, Integer dx, Integer dy) {
        Node node = plan.target;
        boolean within = node == plan.source;
        if (within && (dx != null || dy != null)) {
            Node root = plan.scene.getRoot();
            Point2D from = plan.first != null ? plan.first : plan.start.inScene();
            return new Pointer.Spot(root, root.sceneToLocal(from.add(dx == null ? 0 : dx, dy == null ? 0 : dy)),
                    " by " + (dx == null ? 0 : dx) + "," + (dy == null ? 0 : dy));
        }
        if (dx != null || dy != null) {
            throw new IllegalArgumentException("dx/dy move from the start point; leave out toRef or give toX/toY instead");
        }
        Integer x = Args.optInt(p, "toX");
        Integer y = Args.optInt(p, "toY");
        if (x != null && y != null) {
            if (within) { // may be outside: the node that was pressed gets the mouse there too
                Bounds box = node.localToParent(node.getLayoutBounds());
                return new Pointer.Spot(node, node.parentToLocal(box.getMinX() + x, box.getMinY() + y), " " + x + "," + y);
            }
            return named(Pointer.at(node, x, y).spot(), " " + x + "," + y);
        }
        String value = Text.isBlank(p.get("toValue")) ? null : p.get("toValue").trim();
        if (value != null && node instanceof Slider) {
            return valueSpot((Slider) node, value);
        }
        if (value != null && node instanceof SplitPane) {
            return dividerSpot((SplitPane) node, value, within ? plan.start : null);
        }
        return itemSpot(node, p, value);
    }

    private static Pointer.Spot itemSpot(Node node, Map<String, String> p, String value) {
        Integer row = Args.optInt(p, "toRow");
        boolean afterLast = false;
        boolean header = "true".equalsIgnoreCase(p.get("toHeader"));
        int count = node instanceof TableView || node instanceof TreeTableView || node instanceof ListView
                || node instanceof TreeView ? FxItems.rows((Control) node) : -1;
        if (row != null && row == count && count > 0) {
            row = count - 1; // one past the end: after the last entry
            afterLast = true;
        }
        Map<String, String> params = new HashMap<String, String>();
        params.put("row", row == null ? null : String.valueOf(row));
        params.put("col", p.get("toCol"));
        params.put("value", value);
        params.put("header", p.get("toHeader"));
        Pointer.Spot spot = FxItems.spot(node, params, null);
        if (spot == null) {
            if (value != null || row != null) {
                throw new IllegalArgumentException(FxSteps.describe(node)
                        + " has no items; give toX/toY or leave out toValue/toRow");
            }
            return named(Pointer.at(node, null, null).spot(), " its center");
        }
        String at = afterLast ? "after" : Text.isBlank(p.get("at")) ? "on" : p.get("at").trim().toLowerCase(Locale.ROOT);
        if (!at.equals("before") && !at.equals("on") && !at.equals("after")) {
            throw new IllegalArgumentException("at must be before, on or after");
        }
        Bounds r = spot.node.getLayoutBounds();
        double size = header ? r.getWidth() : r.getHeight();
        double start = header ? r.getMinX() : r.getMinY();
        double along = at.equals("before") ? start + size / 8 : at.equals("after") ? start + size * 7 / 8
                : start + size / 2;
        Point2D point = header ? new Point2D(along, spot.point.getY()) : new Point2D(spot.point.getX(), along);
        Pointer.ensureReachable(spot.node, point, node);
        return new Pointer.Spot(spot.node, point, (at.equals("on") ? "" : " " + at) + spot.what, spot.row, spot.col);
    }

    private static double number(String value, String what) {
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(what + " must be a number here: " + value);
        }
    }

    /** Where the middle of a slider's thumb has to be for a value. */
    private static Pointer.Spot valueSpot(Slider slider, String text) {
        double min = slider.getMin();
        double max = slider.getMax();
        double value = number(text, "toValue");
        if (value < min || value > max) {
            throw new IllegalArgumentException("toValue " + FxText.number(value) + " is outside the slider's range "
                    + FxText.number(min) + ".." + FxText.number(max));
        }
        Node thumb = part(slider, "thumb", 0);
        if (thumb == null) {
            throw new IllegalArgumentException(FxSteps.describe(slider) + " is drawn without a thumb of JavaFX's; "
                    + "give dx/dy or toX/toY instead of toValue");
        }
        boolean horizontal = slider.getOrientation() == Orientation.HORIZONTAL;
        Bounds t = slider.sceneToLocal(thumb.localToScene(thumb.getLayoutBounds()));
        double way = horizontal
                ? slider.getWidth() - slider.getInsets().getLeft() - slider.getInsets().getRight() - t.getWidth()
                : slider.getHeight() - slider.getInsets().getTop() - slider.getInsets().getBottom() - t.getHeight();
        double by = max > min ? (value - slider.getValue()) / (max - min) * way : 0;
        Point2D middle = new Point2D((t.getMinX() + t.getMaxX()) / 2, (t.getMinY() + t.getMaxY()) / 2);
        return new Pointer.Spot(slider, horizontal ? middle.add(by, 0) : middle.add(0, -by), " value " + FxText.number(value));
    }

    private static Pointer.Spot dividerSpot(SplitPane split, String text, Pointer.Spot from) {
        List<Node> dividers = dividers(split);
        int index = from == null ? 0 : Math.max(0, dividers.indexOf(from.node));
        if (dividers.isEmpty()) {
            throw new IllegalArgumentException(FxSteps.describe(split) + " has no divider");
        }
        double location = number(text, "toValue");
        double by = location - dividerAt(split, index);
        Node divider = dividers.get(index);
        Point2D at = split.sceneToLocal(divider.localToScene(center(divider)));
        at = split.getOrientation() == Orientation.HORIZONTAL ? at.add(by, 0) : at.add(0, by);
        return new Pointer.Spot(split, at, " divider location " + FxText.number(location));
    }

    /** The dividers of a split pane itself, not of one inside it, in order. */
    private static List<Node> dividers(final SplitPane split) {
        List<Node> found = new ArrayList<Node>();
        for (Node child : split.getChildrenUnmodifiable()) {
            if (child.getStyleClass().contains("split-pane-divider")) {
                found.add(child);
            }
        }
        final boolean horizontal = split.getOrientation() == Orientation.HORIZONTAL;
        Collections.sort(found, new Comparator<Node>() {
            public int compare(Node a, Node b) {
                return horizontal ? Double.compare(a.getLayoutX(), b.getLayoutX())
                        : Double.compare(a.getLayoutY(), b.getLayoutY());
            }
        });
        return found;
    }

    private static long dividerAt(SplitPane split, int index) {
        double[] positions = split.getDividerPositions();
        return Math.round((index < positions.length ? positions[index] : 0)
                * (split.getOrientation() == Orientation.HORIZONTAL ? split.getWidth() : split.getHeight()));
    }

    /** The part of a control that JavaFX's own skins give a style class. */
    private static Node part(Parent in, String styleClass, int depth) {
        for (Node child : in.getChildrenUnmodifiable()) {
            if (child.getStyleClass().contains(styleClass)) {
                return child;
            }
            Node found = child instanceof Parent && depth < 5 ? part((Parent) child, styleClass, depth + 1) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Whether the application listens for the start of a drag on a node or around it. */
    private static boolean isDragSource(Node node) {
        for (Node at = node; at != null; at = FxWindows.container(at)) {
            // the headers of JavaFX's own tables have a handler that only swallows the event
            if (at.getOnDragDetected() != null && !at.getClass().getName().endsWith("TableColumnHeader")) {
                return true;
            }
        }
        return false;
    }

    static Point2D onScreen(Pointer.Spot spot) {
        return onScreen(spot.node.getScene(), spot.inScene());
    }

    private static Point2D onScreen(Scene scene, Point2D at) {
        return at.add(Pointer.origin(scene.getWindow()));
    }

    private static Point2D inScene(Scene scene, Point2D screen) {
        return screen.subtract(Pointer.origin(scene.getWindow()));
    }

    // ---------------------------------------------------------------- the drag

    private static List<Runnable> steps(final Plan plan) {
        List<Runnable> press = Pointer.click(plan.from, 1, plan.button, plan.heldAtPress);
        List<Runnable> steps = new ArrayList<Runnable>();
        steps.add(press.get(0)); // the arrival
        final Runnable down = press.get(1);
        steps.add(new Runnable() {
            public void run() {
                plan.first = plan.start.inScene();
                plan.at = plan.first;
                down.run();
                lookForFlight(plan);
            }
        });
        for (int i = 1; i <= plan.moves; i++) {
            final int n = i;
            steps.add(new Runnable() {
                public void run() {
                    move(plan, n);
                }
            });
        }
        steps.add(new Runnable() {
            public void run() {
                if (!plan.over && plan.flight != null) {
                    plan.flight.rest(); // the mouse stands still over the target for a moment
                }
            }
        });
        steps.add(new Runnable() {
            public void run() {
                if (plan.over) {
                    return;
                }
                if (plan.flight == null) {
                    if (plan.mode.equals("transfer")) {
                        plan.problem = plan.sourceName + " is not a drag source: it did not start drag and drop when "
                                + "it was dragged; to move something on screen use mode=mouse";
                    }
                    release(plan);
                } else {
                    plan.over = true;
                    plan.flight.drop();
                }
            }
        });
        return steps;
    }

    private static void move(Plan plan, int n) {
        if (plan.over) {
            return;
        }
        if (!FxInternals.hasPeer(plan.scene)) {
            plan.problem = "Stopped after " + (n - 1) + " of " + plan.moves + " mouse moves: the window was closed.";
            plan.over = true;
            return;
        }
        Window modal = FxWindows.blockerOf(plan.scene.getWindow());
        if (modal != null) {
            stop(plan, "Stopped after " + (n - 1) + " of " + plan.moves + " mouse moves: modal dialog "
                    + Text.quote(FxWindows.title(modal)) + " opened.");
            return;
        }
        if (n == 1 && (plan.mayScroll || plan.mode.equals("transfer"))) {
            // so far that it counts as a drag: scrolling first would put another row into the cell that was pressed
            Point2D way = plan.last.subtract(plan.first);
            double distance = way.distance(Point2D.ZERO);
            drag(plan, plan.first.add(distance < 1 ? new Point2D(DETECTED, 0) : way.multiply(DETECTED / distance)));
            if (plan.over) {
                return;
            }
        }
        try {
            if (n == 1 || plan.flight != null && n == plan.moves) {
                // on the way to a drop the application may have scrolled or made room; a place off screen is scrolled to
                plan.end = plan.to.spot();
                plan.last = inScene(plan.scene, onScreen(plan.end));
            }
        } catch (RuntimeException e) { // also what the application's cells throw
            stop(plan, "Stopped after " + (n - 1) + " of " + plan.moves + " mouse moves, the mouse was let go there: "
                    + (e instanceof IllegalArgumentException ? e.getMessage() : e)
                    + (e instanceof NotReady ? ((NotReady) e).hint : ""));
            return;
        }
        plan.at = plan.first.add(plan.last.subtract(plan.first).multiply((double) n / plan.moves));
        if (plan.flight != null) {
            plan.flight.move(onScreen(plan.scene, plan.at), n == plan.moves);
        } else {
            drag(plan, plan.at);
            if (plan.flight != null && !plan.over && n == plan.moves) {
                plan.flight.move(onScreen(plan.scene, plan.at), true);
            }
        }
        plan.done = n;
    }

    private static void drag(Plan plan, Point2D at) {
        Pointer.send(plan.scene, at, MouseEvent.MOUSE_DRAGGED, plan.button, plan.held, true);
        lookForFlight(plan);
    }

    /** After an event with the button down: whether the application has started drag and drop with it. */
    private static void lookForFlight(Plan plan) {
        FxDragsInternals.Board board = STARTED.remove(plan.scene);
        if (board == null) {
            return;
        }
        plan.flight = new Flight(plan, board);
        if (plan.mode.equals("mouse")) {
            stop(plan, "Dragging " + plan.sourceName + " with in-application mouse events starts drag and drop, which "
                    + "mode=mouse cannot do: nothing was dropped, and the source was told so. Use mode=transfer (the "
                    + "default for it) or mode=os.");
            return;
        }
        try {
            board.send();
        } catch (IllegalArgumentException e) {
            plan.flight = null; // JavaFX fails at this point too, and the mouse stays with the application
            stop(plan, "Nothing was dragged: JavaFX cannot hand over what " + plan.sourceName + " put on the dragboard ("
                    + e.getMessage() + (e.getCause() == null ? "" : ": " + e.getCause())
                    + "). With the real mouse the drag fails in the same way.");
            return;
        }
        String cannot = plan.flight.takeOff();
        if (cannot != null) {
            stop(plan, cannot);
        }
    }

    /** Ends a drag before its end: without a drop, and with the button up. */
    private static void stop(Plan plan, String problem) {
        plan.problem = problem;
        if (plan.flight != null) {
            plan.over = true;
            plan.flight.end(null);
        } else {
            release(plan);
        }
    }

    private static void release(Plan plan) {
        plan.over = true;
        if (!FxInternals.hasPeer(plan.scene)) {
            return;
        }
        Pointer.send(plan.scene, plan.at, MouseEvent.MOUSE_RELEASED, plan.button, plan.held, false);
        if (!FxInternals.hasPeer(plan.scene)) {
            return;
        }
        Point2D at = plan.at;
        if (plan.button == MouseButton.SECONDARY && plan.problem == null) {
            try {
                Point2D screen = onScreen(plan.scene, at);
                FxInternals.menu(plan.scene, at.getX(), at.getY(), screen.getX(), screen.getY(), false);
            } catch (Throwable e) {
                FxSteps.uncaught(e);
            }
        } else if (at.getX() < 0 || at.getY() < 0 || at.getX() >= plan.scene.getWidth()
                || at.getY() >= plan.scene.getHeight()) {
            // until now the window had the mouse although it was outside
            Pointer.send(plan.scene, at, MouseEvent.MOUSE_EXITED, MouseButton.NONE, plan.held, false);
        }
    }

    // ---------------------------------------------------------------- drag and drop

    /** Data of the application's on its way from the source to a target. */
    private static final class Flight {
        private final Plan plan;
        private final FxDragsInternals.Board board;
        TransferMode mode;
        /** The scene it is over, or null. */
        private Scene over;
        private Point2D screen;
        TransferMode accepted;
        String target;
        boolean hasTarget;
        boolean dropping;
        /** The source knows how it ended; not yet while the drop handler shows a dialog. */
        boolean ended;
        TransferMode result;

        Flight(Plan plan, FxDragsInternals.Board board) {
            this.plan = plan;
            this.board = board;
        }

        /** Returns why it cannot go to a target, or null. */
        String takeOff() {
            Set<TransferMode> offered = board.offered;
            Keys.Modifiers held = plan.held;
            mode = plan.action != null ? plan.action : held.ctrl && held.shift ? TransferMode.LINK
                    : held.ctrl ? TransferMode.COPY : offered.contains(TransferMode.MOVE) ? TransferMode.MOVE
                    : offered.contains(TransferMode.COPY) ? TransferMode.COPY : TransferMode.LINK;
            if (!offered.contains(mode)) {
                return plan.sourceName + " allows only " + names(offered) + ", not " + name(mode) + ".";
            }
            return null;
        }

        void move(Point2D to, boolean arrived) {
            screen = to;
            Scene here = arrived && isIn(plan.target.getScene()) ? plan.target.getScene() : sceneAt();
            if (here != over) {
                leave();
                over = here;
                if (over != null) {
                    tell(true);
                }
            } else if (over != null) {
                tell(false);
            }
        }

        void rest() {
            if (over != null && FxInternals.hasPeer(over)) {
                tell(false);
            }
        }

        /** The window on the way, of the two that matter; the one opened last lies on top. */
        private Scene sceneAt() {
            Scene found = null;
            for (Window window : FxInternals.windows()) {
                Scene scene = window.getScene();
                if ((scene == plan.scene || scene == plan.target.getScene()) && isIn(scene)) {
                    found = scene;
                }
            }
            return found;
        }

        private boolean isIn(Scene scene) {
            if (!FxInternals.hasPeer(scene)) {
                return false;
            }
            Point2D at = inScene(scene, screen);
            return at.getX() >= 0 && at.getY() >= 0 && at.getX() < scene.getWidth() && at.getY() < scene.getHeight();
        }

        private void tell(boolean enters) {
            Point2D at = inScene(over, screen);
            accepted = null;
            Object acceptor = null;
            try {
                accepted = enters ? FxDragsInternals.enter(over, at, screen, mode, board)
                        : FxDragsInternals.over(over, at, screen, mode);
                acceptor = FxDragsInternals.acceptor(over);
            } catch (Throwable e) {
                FxSteps.uncaught(e);
            }
            Node hit = FxInternals.pick(over, at.getX(), at.getY());
            target = accepted == null ? null : acceptor == null ? FxSteps.describe(plan.target) : describe(acceptor);
            hasTarget = accepted != null;
            for (Node node = hit; node != null; node = FxWindows.container(node)) {
                hasTarget |= node.getOnDragOver() != null || node.getOnDragDropped() != null;
            }
        }

        private String describe(Object acceptor) {
            String name = FxSteps.describe(acceptor);
            if (acceptor instanceof IndexedCell) {
                if (!name.contains("\"") && !((IndexedCell<?>) acceptor).isEmpty()) {
                    name += " " + ((IndexedCell<?>) acceptor).getIndex();
                }
                for (Node at = FxWindows.container((Node) acceptor); at != null; at = FxWindows.container(at)) {
                    if (at instanceof ListView || at instanceof TableView || at instanceof TreeView
                            || at instanceof TreeTableView) {
                        return name + " in " + FxSteps.describe(at);
                    }
                }
            }
            return name;
        }

        private void leave() {
            if (over != null && FxInternals.hasPeer(over)) {
                try {
                    FxDragsInternals.exit(over);
                } catch (Throwable e) {
                    FxSteps.uncaught(e);
                }
            }
            over = null;
        }

        /** The button goes up: the target gets the data, or the drag leaves it, and the source hears how it went. */
        void drop() {
            Window modal = over == null || !FxInternals.hasPeer(over) ? null : FxWindows.blockerOf(over.getWindow());
            if (modal != null) {
                plan.problem = "Nothing was dropped: modal dialog " + Text.quote(FxWindows.title(modal)) + " opened.";
            } else if (accepted != null && plan.action != null && accepted != plan.action) {
                plan.problem = "Nothing was dropped: " + target + " takes it only as " + name(accepted) + ", not "
                        + name(plan.action) + ". Leave out action, or give action=" + name(accepted) + ".";
            } else if (over != null && FxInternals.hasPeer(over) && accepted != null) {
                Scene scene = over;
                over = null;
                dropping = true;
                try {
                    result = FxDragsInternals.drop(scene, inScene(scene, screen), screen, mode);
                } catch (Throwable e) {
                    FxSteps.uncaught(e);
                }
                land(scene);
                return;
            }
            end(null);
        }

        void end(TransferMode with) {
            Scene scene = over;
            leave();
            result = with;
            land(scene);
        }

        /**
         * The source gets dragDone. No release: JavaFX sends none after drag and drop, only what the mouse does
         * next, which here is to be where the drag ended.
         */
        private void land(Scene scene) {
            if (FxInternals.hasPeer(plan.scene)) {
                try {
                    FxDragsInternals.end(plan.scene, result);
                } catch (Throwable e) {
                    FxSteps.uncaught(e);
                }
            }
            ended = true;
            if (FxInternals.hasPeer(plan.scene)) {
                Point2D at = screen == null ? plan.at : inScene(plan.scene, screen);
                boolean inside = scene == plan.scene || scene == null;
                Pointer.send(plan.scene, at, inside ? MouseEvent.MOUSE_MOVED : MouseEvent.MOUSE_EXITED,
                        MouseButton.NONE, Keys.Modifiers.NONE, false);
            }
        }
    }

    private static String name(TransferMode mode) {
        return mode.name().toLowerCase(Locale.ROOT);
    }

    private static String names(Set<TransferMode> modes) {
        StringBuilder sb = new StringBuilder();
        for (TransferMode mode : new TransferMode[]{TransferMode.MOVE, TransferMode.COPY, TransferMode.LINK}) {
            if (modes.contains(mode)) {
                sb.append(sb.length() > 0 ? "/" : "").append(name(mode));
            }
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- the result

    private static Result report(final Plan plan, String waited, Result result, double distance) throws Exception {
        if (result.failed) { // before the press
            return new Result(waited + result.message, result.settled, true);
        }
        StringBuilder sb = new StringBuilder(waited);
        Flight flight = plan.flight;
        if (plan.problem != null) {
            sb.append(plan.problem);
        } else if (flight != null) {
            flightReport(sb, plan, flight);
        } else {
            Keys.Modifiers held = plan.held;
            sb.append("Dragged ").append(plan.route).append(held.isNone() ? "" : " holding " + held)
                    .append(plan.button == MouseButton.PRIMARY ? "" : plan.button == MouseButton.SECONDARY
                            ? " with the right button" : " with the middle button")
                    .append(" (").append(plan.moves).append(" mouse moves, ").append(Math.round(distance)).append(" px)");
        }
        sb.append(result.message);
        if (result.settled && plan.problem == null && flight == null) {
            try {
                sb.append(outcome(plan));
            } catch (Exception e) {
                // only a hint
            }
            if (plan.target != plan.source) {
                sb.append('\n').append(plan.sourceName).append(" did not start drag and drop, so this was a plain mouse "
                        + "drag, as with a real mouse. Anything that happened on ").append(plan.targetName)
                        .append(" comes from the application's own mouse code; check the snapshot.");
            }
        }
        boolean failed = plan.problem != null || flight != null && flight.ended && flight.result == null;
        return new Result(sb.toString(), result.settled, failed);
    }

    private static void flightReport(StringBuilder sb, Plan plan, Flight flight) {
        Object text = flight.board.data.get(DataFormat.PLAIN_TEXT);
        sb.append("Dragged ").append(text instanceof String ? quoted(plan.source, (String) text) + " " : "")
                .append("from ").append(plan.sourceName).append(plan.start.what).append(" to ").append(plan.targetName)
                .append(plan.end.what).append(" (JavaFX drag and drop, ").append(name(flight.mode)).append(")");
        String data = "data as " + FxDragsInternals.names(flight.board.data.keySet()) + ", " + name(flight.mode);
        if (flight.target != null) {
            sb.append("\nDrop target: ").append(flight.target).append('.');
        }
        if (flight.dropping && !flight.ended) {
            sb.append("\nThe target is not done with the drop: its handler waits for something, e.g. a dialog it opened. "
                    + "The source is told how it ended when the handler returns.");
        } else if (!flight.ended) {
            sb.append("\nThe drag was not finished.");
        } else if (!flight.dropping) {
            sb.append(flight.hasTarget ? "\nThe target refused the drop (its drag-over handler did not accept " + data + ")."
                    : "\nNothing at " + plan.targetName + plan.end.what + " accepts drops (nothing there takes " + data
                    + ").").append(" Nothing was dropped; the source was told that the drag ended without a drop.")
                    .append(plan.start.node == plan.end.node && plan.start.row != plan.end.row ? " On the way the rows were "
                            + "scrolled, and JavaFX now shows the target row in the very cell the drag began in, which the "
                            + "application may take for a drop onto itself: drag to a row nearer by first." : "");
        } else if (flight.result == null) {
            sb.append("\nThe target accepted the drop but did not complete it (setDropCompleted(true) was not called, or "
                    + "its handler failed); the source was told that nothing was dropped.");
        } else {
            sb.append("\nThe target took the data (").append(name(flight.result)).append(")")
                    .append(flight.result == TransferMode.MOVE ? " and the source was told to finish the move." : ".");
        }
    }

    /** What is dragged; of a list or table one line per entry, as applications write several into one text. */
    private static String quoted(Node source, String text) {
        String[] lines = FxItems.isVirtual(source) ? text.split("\\r?\\n") : new String[]{text};
        if (lines.length < 2) {
            return Text.quote(text, 60);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(5, lines.length); i++) {
            sb.append(i > 0 ? ", " : "").append(Text.quote(lines[i], 40));
        }
        return sb.append(lines.length > 5 ? " (+" + (lines.length - 5) + " more)" : "").toString();
    }

    /** Longest wait for a node that repaints later (e.g. a map rendered in the background). */
    private static final long REPAINT_WAIT_MS = 1500;

    /** After a plain drag: what changed for known controls; for custom-painted nodes whether their picture did. */
    private static String outcome(final Plan plan) throws Exception {
        StringBuilder sb = new StringBuilder();
        String after = FxThread.call(new Callable<String>() {
            public String call() {
                return state(plan.source, plan.onHeader);
            }
        }, FxThread.CHECK_TIMEOUT_MS);
        if (after != null) {
            sb.append('\n').append(plan.sourceName).append(": ");
            sb.append(after.equals(plan.stateBefore) ? "unchanged, " + after : plan.stateBefore + " -> " + after);
            sb.append('.');
        }
        Point2D place = FxThread.call(new Callable<Point2D>() {
            public Point2D call() {
                return place(plan.source);
            }
        }, FxThread.CHECK_TIMEOUT_MS);
        if (place.distance(plan.placeBefore) >= 0.5) {
            return sb.append('\n').append(plan.sourceName).append(": at ").append(place(plan.placeBefore))
                    .append(" -> at ").append(place(place)).append('.').toString();
        }
        if (plan.pictureBefore == null) {
            return sb.toString();
        }
        long deadline = System.currentTimeMillis() + REPAINT_WAIT_MS;
        double percent;
        while (true) {
            BufferedImage now = FxThread.call(new Callable<BufferedImage>() {
                public BufferedImage call() {
                    return FxWindows.isShown(plan.source) ? FxScreenshots.render(plan.source) : null;
                }
            }, FxThread.CHECK_TIMEOUT_MS);
            if (now == null) {
                return sb.toString();
            }
            percent = difference(plan.pictureBefore, now);
            if (percent > 0 || System.currentTimeMillis() > deadline) {
                break;
            }
            Waiting.sleep(150);
        }
        sb.append('\n').append(percent == 0 ? "Its picture did not change."
                : "Its picture changed (" + (percent < 1 ? "<1" : String.valueOf(Math.round(percent))) + "% of the pixels differ).");
        return sb.toString();
    }

    /** Where a node is in what contains it: the application may move it with the mouse. */
    private static Point2D place(Node node) {
        return node.localToParent(node.getLayoutBounds().getMinX(), node.getLayoutBounds().getMinY());
    }

    private static String place(Point2D at) {
        return Math.round(at.getX()) + "," + Math.round(at.getY());
    }

    /** Nodes whose result is best told by their picture: custom-painted ones and those that take drags themselves. */
    private static boolean pictured(Node node) {
        Bounds b = node.getLayoutBounds();
        return (node instanceof Canvas || !FxNaming.isPlatformClass(node.getClass()) || node.getOnMouseDragged() != null)
                && b.getWidth() * b.getHeight() <= 4000000 && b.getWidth() > 0 && b.getHeight() > 0
                && !(node instanceof Slider) && !(node instanceof SplitPane) && !(node instanceof ListView)
                && !(node instanceof TableView) && !(node instanceof TreeView) && !(node instanceof TreeTableView)
                && !(node instanceof TextInputControl);
    }

    /** Percentage of pixels that differ (0 only if none does). */
    private static double difference(BufferedImage a, BufferedImage b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return 100;
        }
        int width = a.getWidth();
        int[] rowA = new int[width];
        int[] rowB = new int[width];
        long differ = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            a.getRGB(0, y, width, 1, rowA, 0, width);
            b.getRGB(0, y, width, 1, rowB, 0, width);
            for (int x = 0; x < width; x++) {
                if (rowA[x] != rowB[x]) {
                    differ++;
                }
            }
        }
        return differ * 100.0 / Math.max(1, (long) width * a.getHeight());
    }

    /** State a drag changes, for controls that have one: slider value, dividers, columns; else null. */
    static String state(Node node, boolean header) {
        if (node instanceof Slider) {
            return "value " + FxText.number(((Slider) node).getValue());
        }
        if (node instanceof SplitPane) {
            StringBuilder sb = new StringBuilder("divider at ");
            for (int i = 0; i < ((SplitPane) node).getDividers().size(); i++) {
                sb.append(i > 0 ? "," : "").append(dividerAt((SplitPane) node, i));
            }
            return sb.toString();
        }
        if (header && (node instanceof TableView || node instanceof TreeTableView)) {
            StringBuilder sb = new StringBuilder("columns ");
            for (TableColumnBase<?, ?> column : FxItems.columns((Control) node)) {
                sb.append(sb.length() > 8 ? ", " : "").append(Text.quote(FxText.of(column), 30)).append(' ')
                        .append(Math.round(column.getWidth())).append("px");
            }
            return sb.toString();
        }
        return null;
    }

    // ---------------------------------------------------------------- no drag of the window system

    /** Drags the application has started with the event just sent, by scene, until the drag tool takes them. */
    private static final Map<Scene, FxDragsInternals.Board> STARTED = new WeakHashMap<Scene, FxDragsInternals.Board>();

    /**
     * Sends a mouse event to a scene so that no drag and drop of the operating system can start from it: that
     * would take the user's real mouse, and the application would hang until the user lets go. A press can be
     * enough to start one, not only a move, and every press passes here, of whatever tool.
     *
     * <p>Twice safe: the scene gets a dragboard of ours before the application can use it, which JavaFX cannot
     * hand to the window system; and once the application has seen "drag detected", the dragboard counts as
     * empty, so JavaFX does not even try. Where the internals for that are missing, the application is not told
     * of the drag at all.
     */
    static void guarded(Scene scene, EventType<MouseEvent> type, Runnable send) {
        STARTED.remove(scene);
        if (type != MouseEvent.MOUSE_PRESSED && type != MouseEvent.MOUSE_DRAGGED) {
            send.run();
            return;
        }
        // at both places: a handler of the same event may replace one of them before "drag detected" comes by
        List<Guard> guards = new ArrayList<Guard>();
        for (ObjectProperty<EventDispatcher> at : Arrays.asList(scene.getWindow().eventDispatcherProperty(),
                scene.eventDispatcherProperty())) {
            if (!at.isBound()) {
                guards.add(new Guard(at, scene));
            }
        }
        if (guards.isEmpty()) {
            throw new IllegalArgumentException("The mouse cannot be used in this window: the application has bound its "
                    + "event dispatchers, and the operating system's drag and drop could start and could not be stopped");
        }
        if (type == MouseEvent.MOUSE_DRAGGED && FxDragsInternals.missing() == null) {
            FxDragsInternals.prepare(scene);
        }
        for (Guard guard : guards) {
            guard.at.set(guard);
        }
        try {
            send.run();
        } finally {
            for (Guard guard : guards) {
                guard.remove();
            }
        }
    }

    private static final class Guard implements EventDispatcher {

        private final ObjectProperty<EventDispatcher> at;
        private final EventDispatcher original;
        private final Scene scene;
        private final boolean internals = FxDragsInternals.missing() == null;
        /** False once the event is through; the application may have kept us in a dispatcher of its own. */
        private boolean active = true;

        Guard(ObjectProperty<EventDispatcher> at, Scene scene) {
            this.at = at;
            this.original = at.get();
            this.scene = scene;
        }

        void remove() {
            active = false;
            if (at.get() == this && !at.isBound()) {
                at.set(original);
            }
        }

        public Event dispatchEvent(Event event, EventDispatchChain tail) {
            if (!active) {
                return original.dispatchEvent(event, tail);
            }
            boolean detected = event.getEventType() == MouseEvent.DRAG_DETECTED;
            if (!internals) {
                return detected ? null : original.dispatchEvent(event, tail);
            }
            // the gesture of a press exists when its event comes by, before the application gets it
            Object gesture = FxDragsInternals.prepare(scene);
            if (!detected) {
                return original.dispatchEvent(event, tail);
            }
            try {
                Event result = original.dispatchEvent(event, tail);
                FxDragsInternals.Board board = FxDragsInternals.offered(gesture);
                // the gesture is over if the application showed a dialog first and the mouse was let go meanwhile
                if (board != null && gesture == FxDragsInternals.gesture(scene)) {
                    STARTED.put(scene, board);
                }
                return result;
            } finally {
                FxDragsInternals.clear(gesture);
            }
        }
    }
}
