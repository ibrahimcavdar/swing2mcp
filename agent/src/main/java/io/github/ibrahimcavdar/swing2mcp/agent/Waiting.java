package io.github.ibrahimcavdar.swing2mcp.agent;

import java.util.Map;
import java.util.concurrent.Callable;

import static io.github.ibrahimcavdar.swing2mcp.agent.Args.intParam;

/** Waiting for the application: until a component can take input, and never forever for a UI thread. */
public final class Waiting {

    /** How long an action waits for its component to become usable, unless timeoutMs is given. */
    public static final long DEFAULT_WAIT_MS = 10000;
    private static final long CHECK_TIMEOUT_MS = 3000;
    private static final long POLL_MS = 100;

    private Waiting() {
    }

    /** The thread a toolkit's components belong to. */
    public interface UiThread {
        /** Runs the task there and waits for it, at most timeoutMs ({@link BusyException}). */
        <T> T call(Callable<T> task, long timeoutMs) throws Exception;
    }

    /** For checks that go to the UI threads themselves: run on the calling thread. */
    static final UiThread CALLER = new UiThread() {
        public <T> T call(Callable<T> task, long timeoutMs) throws Exception {
            return task.call();
        }
    };

    public static final class BusyException extends Exception {
        public BusyException(String message) {
            super(message);
        }
    }

    /** A step decided that the action cannot go on; its message ends the result. */
    public static final class Stopped extends RuntimeException {
        public Stopped(String message) {
            super(message);
        }
    }

    /** While a request waited, another toolkit came into use: it has to start again, with that one as well. */
    static final class Restart extends RuntimeException {
        Restart() {
            super("another UI toolkit came into use");
        }
    }

    /** Asked by a request's first wait only: once a component was found, input may have been sent. */
    private static final ThreadLocal<Callable<Boolean>> RESTART = new ThreadLocal<Callable<Boolean>>();

    static void restartWhen(Callable<Boolean> changed) {
        if (changed == null) {
            RESTART.remove();
        } else {
            RESTART.set(changed);
        }
    }

    /** The component cannot take input yet; the action waits and checks again. */
    public static final class NotReady extends IllegalArgumentException {
        /** What to do if it stays this way, added to the error after the wait. */
        public final String hint;

        public NotReady(String message) {
            this(message, "");
        }

        public NotReady(String message, String hint) {
            super(message);
            this.hint = hint;
        }
    }

    /**
     * Runs the check on the UI thread until it no longer throws {@link NotReady} or the wait times out.
     * Other exceptions (wrong component type, bad index) fail at once. When the action had to wait,
     * {@code waited} receives a note for the result.
     */
    public static <T> T whenUsable(UiThread ui, Map<String, String> p, StringBuilder waited, Callable<T> check) throws Exception {
        long timeout = Math.max(0, intParam(p, "timeoutMs", (int) DEFAULT_WAIT_MS));
        long start = System.currentTimeMillis();
        String firstReason = null;
        while (true) {
            try {
                T result = ui.call(check, CHECK_TIMEOUT_MS);
                RESTART.remove();
                if (firstReason != null) {
                    waited.append("Waited ").append(System.currentTimeMillis() - start).append(" ms (")
                            .append(firstReason).append("). ");
                }
                return result;
            } catch (Exception e) {
                if (!(e instanceof NotReady) && !(e instanceof BusyException)) {
                    throw e;
                }
                if (firstReason == null) {
                    firstReason = e instanceof NotReady ? e.getMessage() : "the UI thread was busy";
                }
                long elapsed = System.currentTimeMillis() - start;
                if (elapsed >= timeout) {
                    if (e instanceof BusyException) {
                        throw e;
                    }
                    String reason = e.getMessage();
                    throw new IllegalArgumentException(Character.toUpperCase(reason.charAt(0)) + reason.substring(1)
                            + " (still after waiting " + elapsed + " ms)"
                            + ((NotReady) e).hint);
                }
                Callable<Boolean> changed = RESTART.get();
                if (changed != null && changed.call()) {
                    throw new Restart();
                }
                sleep(Math.min(POLL_MS, timeout - elapsed));
            }
        }
    }

    public static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
