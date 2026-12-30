package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Text;

import javafx.event.EventHandler;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Keys through the operating system (mode=os), for the rare case where events inside the application are not
 * enough. As in the Swing adapter: the window must be in front and focused, that is proved before the first
 * key by a move of the pointer that has to arrive in it, and before every key we check that the application
 * still has the focus, so keys never go to another program. For request threads; JavaFX wants its robot on
 * its own thread, so each use is a short task there.
 */
final class FxOsKeys {

    private static final long FOCUS_WAIT_MS = 2000;

    private final Window window;
    private FxInternals.OsInput input;
    private int sent;
    /** Key presses that really arrived in the application, to detect keys that went nowhere. */
    private volatile int arrived;
    private final EventHandler<KeyEvent> counter = new EventHandler<KeyEvent>() {
        public void handle(KeyEvent event) {
            arrived++;
        }
    };

    private FxOsKeys(Window window) {
        this.window = window;
    }

    /** Brings the window of target (or the key window) to the front and focuses target. */
    static FxOsKeys open(final Node target) throws Exception {
        final Window window = call(new Callable<Window>() {
            public Window call() {
                Window w = target != null ? FxWindows.base(FxWindows.windowOf(target)) : FxWindows.targetWindow();
                if (w == null) {
                    throw new IllegalArgumentException("No visible window to send keys to");
                }
                if (!(w instanceof Stage)) {
                    throw new IllegalArgumentException("mode=os is not possible for JavaFX content inside a Swing "
                            + "window; leave it out: the default sends keys inside the application");
                }
                FxWindows.noteWindow(w);
                if (!w.isFocused()) {
                    ((Stage) w).toFront();
                    w.requestFocus();
                }
                return w;
            }
        });
        if (!waitFor(new Callable<Boolean>() {
            public Boolean call() {
                return window.isFocused();
            }
        })) {
            throw new IllegalArgumentException("mode=os needs the application window in front, and the operating "
                    + "system did not let it come forward (only the program in front may do that). Click the "
                    + "application window once and try again, or leave out mode=os: the default needs no focus.");
        }
        if (target != null) {
            call(new Callable<Object>() {
                public Object call() {
                    Keys.requestFocus(target);
                    return null;
                }
            });
            if (!waitFor(new Callable<Boolean>() {
                public Boolean call() {
                    return Keys.hasFocus(target);
                }
            })) {
                throw new IllegalArgumentException(call(new Callable<String>() {
                    public String call() {
                        return Keys.focusRefused(target, false);
                    }
                }));
            }
        }
        final FxOsKeys keys = new FxOsKeys(window);
        try {
            call(new Callable<Object>() {
                public Object call() {
                    keys.input = new FxInternals.OsInput();
                    window.addEventFilter(KeyEvent.KEY_PRESSED, keys.counter);
                    return null;
                }
            });
            keys.checkOnTop(target);
            return keys;
        } catch (Exception e) {
            keys.close();
            throw e;
        }
    }

    /**
     * Proves that the application is really in front at the middle of target before anything is pressed: moves
     * the pointer there and checks that the move arrives. JavaFX's own focus state is not enough: Windows may
     * refuse to bring the window forward while the application still believes it is focused.
     */
    private void checkOnTop(final Node target) throws Exception {
        final Point2D[] at = new Point2D[2];
        final int[] seen = {0};
        final EventHandler<MouseEvent> listener = new EventHandler<MouseEvent>() {
            public void handle(MouseEvent event) {
                seen[0]++;
            }
        };
        final List<EventType<MouseEvent>> types = new ArrayList<EventType<MouseEvent>>();
        types.add(MouseEvent.MOUSE_MOVED);
        types.add(MouseEvent.MOUSE_ENTERED_TARGET);
        call(new Callable<Object>() {
            public Object call() {
                Node owner = target != null ? target : window.getScene().getFocusOwner();
                Node node = owner != null ? owner : window.getScene().getRoot();
                Bounds bounds = node.localToScreen(node.getLayoutBounds());
                at[0] = new Point2D((bounds.getMinX() + bounds.getMaxX()) / 2,
                        (bounds.getMinY() + bounds.getMaxY()) / 2);
                at[1] = input.pointer();
                for (EventType<MouseEvent> type : types) {
                    window.addEventFilter(type, listener);
                }
                input.move(at[0].getX() + 4, at[0].getY() + 4);
                return null;
            }
        });
        try {
            Thread.sleep(40);
            move(at[0]);
            long deadline = System.currentTimeMillis() + 1000;
            while (count(seen) == 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
        } finally {
            call(new Callable<Object>() {
                public Object call() {
                    for (EventType<MouseEvent> type : types) {
                        window.removeEventFilter(type, listener);
                    }
                    return null;
                }
            });
            move(at[1]);
        }
        if (count(seen) == 0) {
            throw new IllegalArgumentException("mode=os needs the application window in front, but at "
                    + Math.round(at[0].getX()) + "," + Math.round(at[0].getY()) + " the pointer is over another "
                    + "program or a locked screen (the operating system did not let the application come forward). "
                    + "Nothing was pressed. Click the application window once and try again, or leave out mode=os: "
                    + "the default works in the background.");
        }
    }

    private static int count(final int[] seen) throws Exception {
        return call(new Callable<Integer>() {
            public Integer call() {
                return seen[0];
            }
        });
    }

    private void move(final Point2D to) throws Exception {
        call(new Callable<Object>() {
            public Object call() {
                input.move(to.getX(), to.getY());
                return null;
            }
        });
    }

    void type(String text) throws Exception {
        for (Keys.Stroke stroke : Keys.forText(text)) {
            stroke(stroke);
        }
    }

    void stroke(final Keys.Stroke stroke) throws Exception {
        if (stroke.code == KeyCode.UNDEFINED) {
            throw new IllegalArgumentException("mode=os cannot type " + Text.quote(stroke.label) + " (no key for it)");
        }
        call(new Callable<Object>() {
            public Object call() {
                // a dialog the application opened in between has the focus too: still this program
                if (FxWindows.focused() == null) {
                    throw new IllegalArgumentException("Stopped after " + sent + " key(s): the application window "
                            + "lost the focus, and further keys would go to another program");
                }
                press(stroke);
                return null;
            }
        });
        sent++;
        Thread.sleep(10);
    }

    private void press(Keys.Stroke stroke) {
        boolean graph = stroke.held.isAltGraph();
        KeyCode[] keys = {stroke.held.ctrl && !graph ? KeyCode.CONTROL : null,
                stroke.held.alt && !graph ? KeyCode.ALT : null, stroke.held.shift ? KeyCode.SHIFT : null,
                stroke.held.meta ? KeyCode.META : null, graph ? KeyCode.ALT_GRAPH : null, stroke.code};
        int down = 0;
        try {
            for (KeyCode key : keys) {
                if (key != null) {
                    input.key(key, true);
                }
                down++;
            }
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("mode=os cannot type " + Text.quote(stroke.label) + " on this keyboard");
        } finally {
            for (int i = down - 1; i >= 0; i--) {
                if (keys[i] != null) {
                    input.key(keys[i], false);
                }
            }
        }
    }

    /**
     * Waits until the operating system has delivered the keys and checks that they arrived (a locked screen or
     * another program's keyboard grab swallows them silently).
     */
    void finish() throws Exception {
        Thread.sleep(200);
        FxThread.flush(FxThread.CHECK_TIMEOUT_MS);
        if (sent > 0 && arrived == 0) {
            throw new IllegalArgumentException("The operating system did not deliver the keys to the application "
                    + "(is the screen locked?). Leave out mode=os: the default sends keys inside the application.");
        }
    }

    /** Lets go of the robot and the window; does not wait for a busy application. */
    void close() {
        FxThread.post(new Runnable() {
            public void run() {
                window.removeEventFilter(KeyEvent.KEY_PRESSED, counter);
                if (input != null) {
                    input.close();
                    input = null;
                }
            }
        });
    }

    private static <T> T call(Callable<T> task) throws Exception {
        return FxThread.call(task, FxThread.CHECK_TIMEOUT_MS);
    }

    private static boolean waitFor(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + FOCUS_WAIT_MS;
        while (true) {
            if (call(condition)) {
                return true;
            }
            if (System.currentTimeMillis() > deadline) {
                return false;
            }
            Thread.sleep(50);
        }
    }
}
