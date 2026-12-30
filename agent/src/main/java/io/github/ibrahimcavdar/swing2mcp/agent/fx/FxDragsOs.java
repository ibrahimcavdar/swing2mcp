package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Args;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;

import javafx.event.EventHandler;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.input.DragEvent;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;

import java.util.Map;
import java.util.concurrent.Callable;

/**
 * A drag with the real mouse pointer, for drops that leave the application's JavaFX: into its Swing content or
 * another program. The window comes to the front first; before every move we check that the application still
 * has the focus, so the drag never continues in another program by accident. Afterwards the pointer goes back
 * where it was. The robot belongs to the JavaFX thread, so each use is a short task there.
 */
final class FxDragsOs {

    private final FxDrags.Plan plan;
    private final Window window;
    private FxInternals.OsInput mouse;
    private int pressed;
    private String nativeDrag;
    private final EventHandler<InputEvent> watcher = new EventHandler<InputEvent>() {
        public void handle(InputEvent event) {
            if (event.getEventType() == MouseEvent.MOUSE_PRESSED) {
                pressed++;
            } else if (event.getEventType() == DragEvent.DRAG_DONE) {
                Object mode = ((DragEvent) event).getTransferMode();
                nativeDrag = mode == null ? "ended without a drop"
                        : "dropped (" + String.valueOf(mode).toLowerCase(java.util.Locale.ROOT) + ")";
            }
        }
    };

    private FxDragsOs(FxDrags.Plan plan) {
        this.plan = plan;
        this.window = FxWindows.windowOf(plan.source);
    }

    static Result drag(final FxDrags.Plan plan, Map<String, String> p, String description) throws Exception {
        final FxDragsOs drag = call(new Callable<FxDragsOs>() {
            public FxDragsOs call() {
                FxWindows.noteWindow(FxWindows.windowOf(plan.source));
                return new FxDragsOs(plan);
            }
        });
        FxOsKeys.open(null).close(); // brings the window to the front and proves that it is there
        return drag.run(p, description);
    }

    private Result run(Map<String, String> p, String description) throws Exception {
        final Point2D[] points = call(new Callable<Point2D[]>() {
            public Point2D[] call() {
                Point2D from = FxDrags.onScreen(plan.from.spot());
                return new Point2D[]{from, FxDrags.onScreen(plan.to.spot())};
            }
        });
        double distance = points[0].distance(points[1]);
        Integer steps = Args.optInt(p, "steps");
        Integer duration = Args.optInt(p, "durationMs");
        int moves = Math.max(2, Math.min(200, steps != null ? steps : (int) Math.max(6, Math.min(30, distance / 12))));
        int gap = Math.max(5, Math.max(100, Math.min(10000, duration != null ? duration : 500)) / moves);
        final KeyCode[] keys = {plan.held.ctrl ? KeyCode.CONTROL : null, plan.held.shift ? KeyCode.SHIFT : null,
                plan.held.alt ? KeyCode.ALT : null, plan.held.meta ? KeyCode.META : null};
        final Point2D home = call(new Callable<Point2D>() {
            public Point2D call() {
                mouse = new FxInternals.OsInput();
                window.addEventFilter(MouseEvent.MOUSE_PRESSED, watcher);
                window.addEventFilter(DragEvent.DRAG_DONE, watcher);
                return mouse.pointer();
            }
        });
        boolean down = false;
        int done = 0;
        try {
            move(points[0], 0);
            Thread.sleep(60);
            down = true;
            press(keys, true);
            Thread.sleep(60);
            for (int i = 1; i <= moves; i++) {
                move(points[0].add(points[1].subtract(points[0]).multiply((double) i / moves)), i - 1);
                Thread.sleep(gap);
                done = i;
            }
            Thread.sleep(80);
        } finally {
            if (down) {
                press(keys, false);
            }
            Thread.sleep(150);
            call(new Callable<Object>() {
                public Object call() {
                    mouse.move(home.getX(), home.getY());
                    mouse.close();
                    return null;
                }
            });
            Thread.sleep(150);
            FxThread.flush(FxThread.CHECK_TIMEOUT_MS);
            for (EventType<? extends InputEvent> type : java.util.Arrays.<EventType<? extends InputEvent>>asList(
                    MouseEvent.MOUSE_PRESSED, DragEvent.DRAG_DONE)) {
                unwatch(type);
            }
        }
        if (pressed == 0) {
            throw new IllegalArgumentException("The operating system did not deliver the mouse to the application (is the "
                    + "screen locked, or another window on top at " + Math.round(points[0].getX()) + ","
                    + Math.round(points[0].getY()) + "?). Leave out mode=os: mode=mouse and mode=transfer work inside "
                    + "the application.");
        }
        String after = call(new Callable<String>() {
            public String call() {
                return FxDrags.state(plan.source, plan.onHeader);
            }
        });
        StringBuilder sb = new StringBuilder(" (").append(done).append(" moves, ").append(Math.round(distance))
                .append(" px; the pointer was put back afterwards)");
        if (after != null) {
            sb.append('\n').append(plan.sourceName).append(": ").append(after.equals(plan.stateBefore)
                    ? "unchanged, " + after : plan.stateBefore + " -> " + after).append('.');
        }
        if (nativeDrag != null) {
            sb.append("\nThe operating system's drag and drop ").append(nativeDrag).append('.');
        }
        return FxSteps.perform(description + sb, new Runnable() {
            public void run() {
                // only to let the application settle
            }
        });
    }

    private <T extends InputEvent> void unwatch(final EventType<T> type) {
        FxThread.post(new Runnable() {
            public void run() {
                window.removeEventFilter(type, watcher);
            }
        });
    }

    private void move(final Point2D to, final int moves) throws Exception {
        call(new Callable<Object>() {
            public Object call() {
                if (FxWindows.focused() == null) {
                    throw new IllegalArgumentException("Stopped after " + moves + " mouse move(s): the application window "
                            + "lost the focus, and the drag would continue in another program. The button was released.");
                }
                mouse.move(to.getX(), to.getY());
                return null;
            }
        });
    }

    /** Keys go down before the button and up after it. */
    private void press(final KeyCode[] keys, final boolean press) throws Exception {
        call(new Callable<Object>() {
            public Object call() {
                if (!press) {
                    mouse.button(plan.button, false);
                }
                for (KeyCode key : keys) {
                    if (key != null) {
                        mouse.key(key, press);
                    }
                }
                if (press) {
                    mouse.button(plan.button, true);
                }
                return null;
            }
        });
    }

    private static <T> T call(Callable<T> task) throws Exception {
        return FxThread.call(task, FxThread.CHECK_TIMEOUT_MS);
    }
}
