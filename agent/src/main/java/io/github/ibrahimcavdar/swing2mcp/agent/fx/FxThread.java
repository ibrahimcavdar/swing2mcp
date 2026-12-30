package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.ErrorMonitor;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.BusyException;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.UiThread;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;

import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Helpers for running code on the JavaFX thread without ever blocking forever.
 *
 * <p>{@code Platform.runLater} has four outcomes: the task runs; it throws, because the application has not
 * started JavaFX; it blocks for good, because JavaFX failed to start (a second copy in the same JVM); it
 * returns and the task never runs, because JavaFX has ended. So the state is looked at first, and where it
 * cannot be read, runLater is called on a thread that may be lost. {@code Platform.isFxApplicationThread} is
 * not used: it would start the toolkit.
 */
final class FxThread {

    static final String ENDED = "The application's JavaFX has ended (its last window was closed, or it called "
            + "Platform.exit) and cannot come back in this process; its windows are gone. "
            + "Use stop_app and launch_app to start the application again";
    private static final String NOT_STARTED = "The application has not started JavaFX yet";
    /** For a task that only looks, or sends one event. */
    static final long CHECK_TIMEOUT_MS = 3000;
    private static final long SLICE_MS = 200;
    private static final long PROBE_MS = 1000;

    /** The JavaFX thread, once a task of ours has run on it. */
    private static volatile Thread thread;
    /** Where the state cannot be read: runLater did not come back, so it is not called again. */
    private static volatile boolean blocked;
    private static final AtomicBoolean WATCH_PENDING = new AtomicBoolean();

    private FxThread() {
    }

    static final UiThread UI = new UiThread() {
        public <T> T call(Callable<T> task, long timeoutMs) throws Exception {
            return FxThread.call(task, timeoutMs);
        }
    };

    /** Any thread; does not block for longer than a second, and that only where the state cannot be read. */
    static boolean isRunning() {
        FxInternals.State state = FxInternals.state();
        if (state != FxInternals.State.UNKNOWN) {
            return state == FxInternals.State.RUNNING && !isDead();
        }
        if (thread != null) {
            return !isDead();
        }
        return !blocked && post(new Runnable() {
            public void run() {
                noteThread();
            }
        });
    }

    static boolean hasEnded() {
        return FxInternals.state() == FxInternals.State.ENDED || isDead();
    }

    private static boolean isDead() {
        Thread t = thread;
        return t != null && !t.isAlive();
    }

    private static void noteThread() {
        thread = Thread.currentThread();
    }

    static <T> T call(Callable<T> task, long timeoutMs) throws Exception {
        if (Thread.currentThread() == thread) {
            return task.call();
        }
        FutureTask<T> future = new FutureTask<T>(task);
        if (!post(future)) {
            throw hasEnded() ? new IllegalArgumentException(ENDED) : new BusyException(NOT_STARTED);
        }
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (true) {
            long left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            try {
                return future.get(Math.max(1, Math.min(SLICE_MS, left)), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                if (hasEnded()) {
                    throw new IllegalArgumentException(ENDED);
                }
                if (left <= SLICE_MS) {
                    future.cancel(false); // what has not begun must not happen later, behind everybody's back
                    throw new BusyException("UI thread (JavaFX Application Thread) did not respond within "
                            + timeoutMs + " ms; the application may be busy");
                }
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof Exception) {
                    throw (Exception) cause;
                }
                throw new RuntimeException(cause);
            } catch (CancellationException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /**
     * Queues a task for the JavaFX thread without waiting for it. Returns false if there is no running JavaFX
     * to take it; true is no promise that it runs, as the toolkit may end at any time.
     */
    static boolean post(final Runnable task) {
        FxInternals.State state = FxInternals.state();
        if (state == FxInternals.State.UNKNOWN) {
            return postWatched(task);
        }
        if (state != FxInternals.State.RUNNING || isDead()) {
            return false;
        }
        try {
            Platform.runLater(noting(task));
            return true;
        } catch (IllegalStateException e) { // not started, whatever the fields say
            return false;
        }
    }

    private static Runnable noting(final Runnable task) {
        return new Runnable() {
            public void run() {
                noteThread();
                task.run();
            }
        };
    }

    /** {@link #post} where the state is unknown: runLater may never return. */
    private static boolean postWatched(final Runnable task) {
        if (blocked || isDead()) {
            return false;
        }
        final AtomicBoolean accepted = new AtomicBoolean();
        final CountDownLatch returned = new CountDownLatch(1);
        Thread caller = new Thread("swing2mcp-javafx") {
            public void run() {
                try {
                    Platform.runLater(noting(task));
                    accepted.set(true);
                } catch (IllegalStateException e) {
                    // not started
                }
                returned.countDown();
            }
        };
        caller.setDaemon(true);
        caller.start();
        try {
            blocked = !returned.await(PROBE_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return accepted.get();
    }

    /**
     * Waits until the JavaFX thread has processed everything queued so far. This also works while a dialog
     * is open, because showAndWait keeps processing events in a nested loop.
     */
    static boolean flush(long timeoutMs) {
        try {
            call(new Callable<Object>() {
                public Object call() {
                    return null;
                }
            }, timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Waits until the scenes have been laid out twice, so that what an action changed has its skin, size and
     * place. Bounded; a JavaFX that draws no frames is only {@link #flush flushed}. Does not wait for
     * animations: some never end.
     */
    static boolean pulse(long timeoutMs) {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicBoolean over = new AtomicBoolean();
        post(new Runnable() {
            public void run() {
                new AnimationTimer() {
                    private int begun;

                    public void handle(long now) {
                        // called where a frame begins, so the third call comes after two whole ones
                        if (++begun > 2 || over.get()) {
                            stop();
                            done.countDown();
                        }
                    }
                }.start();
            }
        });
        try {
            done.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        over.set(true);
        return flush(timeoutMs);
    }

    /** Has the JavaFX thread record its uncaught exceptions, without waiting; one request at a time. */
    static void watchErrors() {
        if (isRunning() && WATCH_PENDING.compareAndSet(false, true) && !post(new Runnable() {
            public void run() {
                WATCH_PENDING.set(false);
                ErrorMonitor.get().checkCurrentThread();
            }
        })) {
            WATCH_PENDING.set(false);
        }
    }

    /** {@link Waiting#whenUsable} with the check run on the JavaFX thread. */
    static <T> T whenUsable(java.util.Map<String, String> p, StringBuilder waited, Callable<T> check)
            throws Exception {
        return Waiting.whenUsable(UI, p, waited, check);
    }
}
