package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.ErrorMonitor;
import io.github.ibrahimcavdar.swing2mcp.agent.Locators;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.NotReady;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.Stopped;

import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TextField;
import javafx.stage.Window;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * How every action of this adapter runs: checked, then step by step on the JavaFX thread, then settled, with
 * the same words in the result as for a Swing application.
 *
 * <p>A step that opens a dialog with showAndWait does not return until the dialog is closed. That is no
 * failure: the task posted behind it still runs, in the dialog's own loop, and the action goes on or ends.
 */
final class FxSteps {

    private static final long SETTLE_TIMEOUT_MS = 5000;
    private static final long PULSE_TIMEOUT_MS = 2000;

    private FxSteps() {
    }

    /** The element that a parameter names, ref for most tools. */
    static Object resolve(Locators locators, Map<String, String> p, String key) throws Exception {
        String ref = p.get(key);
        if (Text.isBlank(ref)) {
            throw new IllegalArgumentException("Missing parameter: " + key);
        }
        return locators.resolve(ref.trim(), p);
    }

    /**
     * Request threads only: {@link Waiting#whenUsable} with the check run on the JavaFX thread, after
     * {@link FxEmbedding#checkHost} for node; null if the action has no node yet.
     */
    static <T> T whenUsable(final Node node, Map<String, String> p, StringBuilder waited, Callable<T> check)
            throws Exception {
        return Waiting.whenUsable(new Waiting.UiThread() {
            public <R> R call(Callable<R> task, long timeoutMs) throws Exception {
                if (node != null) {
                    FxEmbedding.checkHost(node, timeoutMs);
                }
                return FxThread.call(task, timeoutMs);
            }
        }, p, waited, check);
    }

    /**
     * On the JavaFX thread: an exception of the application's that came out of input we sent goes to the
     * handler it reaches with real input, which also reports it in the result.
     */
    static void uncaught(Throwable error) {
        Thread thread = Thread.currentThread();
        try {
            thread.getUncaughtExceptionHandler().uncaughtException(thread, error);
        } catch (Throwable e) {
            // what a handler throws is ignored, as the JVM does
        }
    }

    static Result perform(String description, Runnable action) {
        return perform(description, Collections.singletonList(action), 0);
    }

    /**
     * Request threads only. Each step is a task of its own, so what one causes (a focus listener, a commit)
     * has happened before the next. A step ends the action with {@link Stopped}.
     */
    static Result perform(String description, List<Runnable> steps, long gapMs) {
        final AtomicReference<Throwable> failure = new AtomicReference<Throwable>();
        final AtomicBoolean gaveUp = new AtomicBoolean();
        boolean settled = true;
        int done = 0;
        for (final Runnable step : steps) {
            done++;
            settled = FxThread.post(new Runnable() {
                public void run() {
                    if (failure.get() != null || gaveUp.get()) {
                        return;
                    }
                    try {
                        step.run();
                    } catch (Throwable t) {
                        failure.compareAndSet(null, t);
                    }
                }
            }) && FxThread.flush(SETTLE_TIMEOUT_MS);
            if (!settled || failure.get() != null) {
                break;
            }
            if (gapMs > 0 && done < steps.size()) {
                Waiting.sleep(gapMs);
            }
        }
        if (!settled) {
            gaveUp.set(true); // a step that has not begun must not happen later
        }
        StringBuilder sb = new StringBuilder(description);
        Throwable t = failure.get();
        if (t instanceof Stopped) {
            sb.setLength(0);
            sb.append(t.getMessage());
        } else if (t != null) {
            sb.append("\nAction failed, the application threw an exception:\n")
                    .append(ErrorMonitor.describe("on the UI thread", t).trim());
        }
        if (!settled) {
            if (FxThread.hasEnded()) {
                return new Result(sb.append("\n").append(FxThread.ENDED).append('.').toString(), false,
                        t instanceof Stopped);
            }
            sb.append("\nThe UI thread is still busy after ").append(SETTLE_TIMEOUT_MS)
                    .append(" ms (long-running action?). Use wait_for or snapshot to check later.");
            if (done < steps.size()) {
                sb.append(" The action stopped after step ").append(done).append(" of ").append(steps.size())
                        .append(" (e.g. a key or mouse release was not sent); repeat it if needed.");
            }
            return new Result(sb.toString(), false, t instanceof Stopped);
        }
        Result result = settle(sb);
        return t instanceof Stopped ? new Result(result.message, result.settled, true) : result;
    }

    /** Lets follow-up runLater calls and layout run before the result is reported. */
    private static Result settle(StringBuilder sb) {
        Waiting.sleep(150);
        boolean settled = FxThread.pulse(PULSE_TIMEOUT_MS);
        if (!settled) {
            sb.append(FxThread.hasEnded() ? "\n" + FxThread.ENDED + "."
                    : "\nThe UI thread is still busy (long-running action?). Use wait_for or snapshot to check later.");
        }
        return new Result(sb.toString(), settled);
    }

    /**
     * On the JavaFX thread, before an action on a node: throws {@link NotReady} unless a user could use it
     * now, i.e. it is shown, enabled and in a window that no modal dialog blocks. JavaFX itself does not stop
     * input into a blocked window. Whether something covers the node is the mouse's question, not asked here.
     */
    static void ensureUsable(Node node) {
        if (!FxWindows.isShown(node)) {
            throw new NotReady(describe(node) + " is not visible", "; if it should be, take a new snapshot");
        }
        if (FxCells.isInOtherRow(node)) {
            throw new IllegalArgumentException(describe(node) + " is in another row now: the rows were scrolled or "
                    + "changed; take a new snapshot");
        }
        if (node.isDisabled()) {
            throw new NotReady(describe(node) + " is disabled");
        }
        ensureNotBlocked(FxWindows.windowOf(node));
        if (isBusy(node)) {
            throw new NotReady("blocked by a busy cursor (WAIT) over " + describe(node));
        }
    }

    /**
     * The same for an action without the mouse. The point is not looked at, as a field that is scrolled out can
     * still be reached by Tab, but nobody gets past what covers all of it.
     */
    static void ensureUsableByKeys(Node node) {
        ensureUsable(node);
        Node overlay = Pointer.overlay(node);
        if (overlay != null) {
            throw new NotReady("blocked by a busy overlay (" + describe(overlay) + ")");
        }
    }

    /** Whether the application shows its wait cursor there: it asks the user to wait. */
    private static boolean isBusy(Node node) {
        Node at = node;
        for (int i = 0; i < 1000 && at != null; i++) {
            if (at.getCursor() != null) {
                return at.getCursor() == Cursor.WAIT;
            }
            at = FxWindows.container(at);
        }
        return node.getScene().getCursor() == Cursor.WAIT;
    }

    static void ensureNotBlocked(Window window) {
        FxDialogs.Native system = FxDialogs.openNative();
        if (system != null) {
            throw new NotReady("blocked by " + system.blocker());
        }
        Window modal = FxWindows.blockerOf(window);
        if (modal != null) {
            throw new NotReady("blocked by modal dialog "
                    + Text.quote(FxWindows.title(modal)), "; close it first");
        }
    }

    /** On the JavaFX thread: "Button "Save"", for results and errors. */
    static String describe(Object element) {
        if (element instanceof TextField) {
            Node at = ((Node) element).getParent();
            if (at instanceof Spinner || at instanceof ComboBoxBase) {
                return describe(at); // the text field inside
            }
        }
        if (element instanceof Node && ((Node) element).hasProperties()
                && ((Node) element).getProperties().get(MenuItem.class) instanceof MenuItem) {
            return describe(((Node) element).getProperties().get(MenuItem.class)); // the row of a menu
        }
        String text = null;
        if (element instanceof Node) {
            text = FxNaming.describingText((Node) element);
        } else if (element instanceof MenuItem) {
            text = FxText.of((MenuItem) element);
        } else if (element instanceof Tab) {
            text = FxText.of((Tab) element);
        } else if (element instanceof Window) {
            text = FxWindows.title((Window) element);
        }
        Class<?> type = element.getClass();
        // internal and anonymous classes by the public class they extend
        while (type.getSuperclass() != null && (type.getSimpleName().length() == 0
                || FxNaming.isPlatformClass(type) && !java.lang.reflect.Modifier.isPublic(type.getModifiers()))) {
            type = type.getSuperclass();
        }
        return type.getSimpleName() + (Text.isBlank(text) ? ""
                : " " + Text.quote(text, 60));
    }
}
