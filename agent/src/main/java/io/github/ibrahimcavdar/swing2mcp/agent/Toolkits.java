package io.github.ibrahimcavdar.swing2mcp.agent;

import java.awt.image.BufferedImage;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The application's toolkits, in the order they were added, and which of them answers a request. With one
 * toolkit everything goes to it unchanged. With several:
 *
 * <ul>
 *   <li>a request with a ref or locator goes to the toolkit that owns that element (a locator is searched in
 *       all of them, and is replaced by the ref of what it found);</li>
 *   <li>a request without one (press_key, screenshot, handle_dialog, select_menu) goes to the toolkit that has
 *       an open modal dialog; else the one that has the active window; else the one that shows a window; else
 *       the first. Where two are level, the one added first wins; one whose UI thread does not answer is
 *       passed over;</li>
 *   <li>but keys and menu paths, as with one toolkit, go to the window used last, unless a modal dialog is
 *       open.</li>
 * </ul>
 *
 * Only toolkits that are {@link Toolkit#present present} take part, and a request sees the same ones from
 * {@link #begin} on. With several, a toolkit whose code fails is left out and the others keep working; a
 * busy one is not taken for empty: what cannot be decided without it waits for it.
 *
 * No thread here ever waits for one UI thread from another.
 */
final class Toolkits implements Toolkit.Hosts {

    private static final long SNAPSHOT_TIMEOUT_MS = 5000;
    private static final long CHECK_TIMEOUT_MS = 3000;
    private static final long PING_TIMEOUT_MS = 2000;
    private static final long POLL_MS = 100;
    /** How long an action with dialog=... waits for the dialog to open. */
    private static final long DIALOG_WAIT_MS = 3000;
    /** Content inside content inside content...; deeper than this is not followed. */
    private static final int MAX_NESTING = 4;

    private final RefRegistry refs;
    private final List<Toolkit> toolkits = new CopyOnWriteArrayList<Toolkit>();
    private final ThreadLocal<List<Toolkit>> current = new ThreadLocal<List<Toolkit>>();
    private final Set<String> failures = Collections.synchronizedSet(new HashSet<String>());
    private volatile FxLoader javaFx;
    /** Whose window the last action used: with content of one toolkit inside another's, the outer one. */
    private volatile Toolkit used;
    private volatile boolean shared;

    Toolkits(RefRegistry refs) {
        this.refs = refs;
    }

    void add(Toolkit toolkit) {
        toolkits.add(toolkit);
    }

    /** From now on, adds a toolkit for every copy of JavaFX that the application loads. */
    void lookForJavaFx(Instrumentation inst) {
        javaFx = new FxLoader(inst, refs, this);
    }

    /** The toolkits that take part in this thread's request. */
    List<Toolkit> active() {
        List<Toolkit> of = current.get();
        return of != null ? of : look();
    }

    /** Looks which toolkits take part and keeps to them on this thread until {@link #end} or the next call. */
    void begin() {
        current.set(look());
    }

    /** Whether other toolkits take part now than {@link #begin} found. */
    Callable<Boolean> changed() {
        final List<Toolkit> of = active();
        return javaFx == null ? null : new Callable<Boolean>() {
            public Boolean call() {
                return !look().equals(of);
            }
        };
    }

    void end() {
        current.remove();
    }

    private List<Toolkit> look() {
        if (javaFx != null) {
            toolkits.addAll(javaFx.look());
        }
        List<Toolkit> found = new ArrayList<Toolkit>();
        if (toolkits.size() > 1) {
            for (Toolkit toolkit : toolkits) {
                try {
                    if (toolkit.present()) {
                        found.add(toolkit);
                    }
                } catch (Throwable e) {
                    failed(toolkit, e);
                }
            }
        }
        if (found.isEmpty()) {
            found.add(toolkits.get(0));
        }
        shared = found.size() > 1;
        return found;
    }

    /** Notes, once, that a toolkit's code failed; the others are served without it. */
    void failed(Toolkit toolkit, Throwable error) {
        if (error instanceof VirtualMachineError) {
            throw (VirtualMachineError) error;
        }
        String what = toolkit.getClass().getName() + ": " + error;
        if (failures.add(what)) {
            System.err.println("[swing2mcp] " + what);
        }
    }

    // ---------------------------------------------------------------- which one

    Toolkit owner(Object element) {
        for (Toolkit toolkit : toolkits) {
            if (toolkit.owns(element)) {
                return toolkit;
            }
        }
        return active().get(0);
    }

    /** The toolkit of a class of windows or components, or null. */
    Toolkit forClass(Class<?> type) {
        for (Toolkit toolkit : toolkits) {
            if (toolkit.isElementClass(type)) {
                return toolkit;
            }
        }
        return null;
    }

    String beanWords() {
        StringBuilder sb = new StringBuilder();
        for (Toolkit toolkit : active()) {
            sb.append(sb.length() > 0 ? " or " : "").append(toolkit.beanWords());
        }
        return sb.toString();
    }

    Method initMethod(Class<?> type) {
        Toolkit toolkit = forClass(type);
        return toolkit == null ? null : toolkit.initMethod(type);
    }

    /**
     * The toolkit in front. While one does not answer, only an active window or a modal dialog elsewhere
     * settles it; else it is waited for, like a busy application is by every action.
     */
    private Toolkit front(List<Toolkit> of, Map<String, String> params) throws Exception {
        long timeout = Math.max(0, Args.intParam(params, "timeoutMs", (int) Waiting.DEFAULT_WAIT_MS));
        long start = System.currentTimeMillis();
        while (true) {
            Toolkit found = null;
            Toolkit answered = null;
            int best = Toolkit.NOTHING;
            Waiting.BusyException busy = null;
            for (final Toolkit toolkit : of) {
                int rank;
                try {
                    rank = toolkit.call(rank(toolkit), CHECK_TIMEOUT_MS);
                } catch (Waiting.BusyException e) {
                    busy = e;
                    continue;
                } catch (Throwable e) {
                    failed(toolkit, e);
                    continue;
                }
                if (answered == null) {
                    answered = toolkit;
                }
                if (rank > best) {
                    found = toolkit;
                    best = rank;
                }
            }
            if (busy == null || best >= Toolkit.ACTIVE) {
                return found != null ? found : answered != null ? answered : of.get(0);
            }
            if (System.currentTimeMillis() - start >= timeout) {
                throw busy;
            }
            Waiting.sleep(POLL_MS);
        }
    }

    /** Who answers a request whose element, if it names one, is in the parameter ref. */
    Toolkit forRequest(Map<String, String> params) throws Exception {
        List<Toolkit> of = active();
        if (of.size() == 1) {
            return of.get(0);
        }
        Object element = resolveInPlace(params, "ref");
        return element == null ? front(of, params) : owner(element);
    }

    /** As {@link #forRequest}, for what goes to the window used last if it names no element. */
    Toolkit forKeys(Map<String, String> params) throws Exception {
        List<Toolkit> of = active();
        Toolkit last = used;
        if (of.size() == 1 || !Text.isBlank(params.get("ref")) || last == null || !of.contains(last)) {
            return forRequest(params);
        }
        for (Toolkit toolkit : of) {
            if (modal(toolkit) != null) {
                return forRequest(params);
            }
        }
        return last.call(rank(last), CHECK_TIMEOUT_MS) == Toolkit.NOTHING ? forRequest(params) : last;
    }

    /**
     * As {@link #forKeys}; a menu bar that lies in content of another toolkit belongs to the window that shows it,
     * so it is looked for there too. params then gets its ref.
     */
    Toolkit forMenu(Map<String, String> params) throws Exception {
        Toolkit toolkit = forKeys(params);
        try {
            return menuOwner(toolkit, params);
        } catch (Waiting.BusyException e) {
            return toolkit; // which waits, and says so
        }
    }

    private Toolkit menuOwner(final Toolkit toolkit, Map<String, String> params) throws Exception {
        if (active().size() == 1 || !Text.isBlank(params.get("ref")) || "true".equalsIgnoreCase(params.get("context"))
                || Text.isBlank(params.get("path"))) {
            return toolkit;
        }
        final Object window = toolkit.call(new Callable<Object>() {
            public Object call() {
                return toolkit.keyWindow();
            }
        }, CHECK_TIMEOUT_MS);
        String first = MenuPaths.parts(params.get("path"))[0];
        List<Outline.Entry> all = everything(active());
        // the first bar with such a menu; without one, the first bar, whose error lists its menus
        for (int pass = 0; pass < 2; pass++) {
            for (Outline.Entry bar : all) {
                if ("menubar".equals(Locators.roleOf(bar.line)) && topOf(bar).element == window
                        && (pass == 1 || hasMenu(all, bar, first))) {
                    if (owner(bar.element) != toolkit) {
                        params.put("ref", refs.refFor(bar.element));
                    }
                    return owner(bar.element);
                }
            }
        }
        return toolkit;
    }

    private static boolean hasMenu(List<Outline.Entry> all, Outline.Entry bar, String name) {
        List<String> names = new ArrayList<String>();
        for (Outline.Entry entry : all) {
            if (entry.parent == bar) {
                names.add(String.valueOf(Locators.nameOf(entry.line)));
                if (name.equals(entry.alias)) {
                    return true;
                }
            }
        }
        try {
            MenuPaths.find(names, name, "");
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static Outline.Entry topOf(Outline.Entry entry) {
        Outline.Entry top = entry;
        while (top.parent != null) {
            top = top.parent;
        }
        return top;
    }

    private static Callable<Integer> rank(final Toolkit toolkit) {
        return new Callable<Integer>() {
            public Integer call() {
                return toolkit.front();
            }
        };
    }

    /** As {@link #forRequest}; a drag from one toolkit into another cannot be done. */
    Toolkit forDrag(Map<String, String> params) throws Exception {
        Toolkit source = forRequest(params);
        if (active().size() > 1) {
            Object target = resolveInPlace(params, "toRef");
            if (target != null && owner(target) != source) {
                throw new IllegalArgumentException("Cannot drag between a Swing and a JavaFX component, also where "
                        + "both are in one window; use what the application offers instead, e.g. a button or a menu");
            }
        }
        return source;
    }

    /** The element params names under key, or null; a locator there is replaced by the element's ref. */
    private Object resolveInPlace(Map<String, String> params, String key) throws Exception {
        String target = params.get(key);
        if (Text.isBlank(target)) {
            return null;
        }
        if (Locators.isRef(target)) {
            return refs.resolve(target.trim());
        }
        Object element = locators().resolve(target.trim(), params);
        params.put(key, refs.refFor(element));
        return element;
    }

    /** Locators over everything that can be searched now. */
    Locators locators() {
        return locators(active());
    }

    private Locators locators(final List<Toolkit> of) {
        if (of.size() == 1) {
            final Toolkit toolkit = of.get(0);
            return new Locators(refs, toolkit, new Locators.Source() {
                public List<Outline.Entry> entries() {
                    return toolkit.entries(null).entries();
                }
            });
        }
        return new Locators(refs, Waiting.CALLER, new Locators.Source() {
            public List<Outline.Entry> entries() throws Exception {
                return everything(of);
            }
        });
    }

    /** What is on screen of several toolkits, with the content they show of each other. */
    private List<Outline.Entry> everything(List<Toolkit> of) throws Exception {
        List<Outline.Entry> all = new ArrayList<Outline.Entry>();
        for (final Toolkit toolkit : of) {
            // A busy one fails the search: it may hold the match, or a second one.
            try {
                Outline outline = toolkit.call(new Callable<Outline>() {
                    public Outline call() {
                        return toolkit.entries(null);
                    }
                }, CHECK_TIMEOUT_MS);
                embed(outline, null, false, true, 0);
                all.addAll(outline.entries());
            } catch (Waiting.BusyException e) {
                throw e;
            } catch (Throwable e) {
                failed(toolkit, e);
            }
        }
        return all;
    }

    // ---------------------------------------------------------------- embedded content

    /**
     * Has the other toolkit write what belongs into each slot; returns false if something is missing. For a
     * search (entries) a busy toolkit is an error, for a snapshot it is a line saying so. Request threads only.
     */
    private boolean embed(Outline outline, final Integer maxRows, final boolean expandMenus, final boolean entries,
                          int nesting) throws Waiting.BusyException {
        boolean complete = true;
        List<Outline.Slot> slots = outline.slots();
        for (int i = slots.size() - 1; i >= 0; i--) {
            final Object content = slots.get(i).content;
            final boolean focused = slots.get(i).focused;
            final Toolkit toolkit = owner(content);
            Outline part;
            try {
                if (nesting >= MAX_NESTING) {
                    throw new IllegalStateException("too many levels of embedded content");
                }
                part = toolkit.call(new Callable<Outline>() {
                    public Outline call() {
                        return entries ? toolkit.entries(content)
                                : toolkit.snapshot(content, focused, maxRows, expandMenus);
                    }
                }, entries ? CHECK_TIMEOUT_MS : SNAPSHOT_TIMEOUT_MS);
                complete &= embed(part, maxRows, expandMenus, entries, nesting + 1);
            } catch (Exception e) {
                if (entries && e instanceof Waiting.BusyException) {
                    throw (Waiting.BusyException) e;
                }
                complete = false;
                part = notListed(toolkit, e);
            } catch (LinkageError e) {
                complete = false;
                part = notListed(toolkit, e);
            }
            outline.fill(slots.get(i), part);
        }
        return complete;
    }

    private Outline notListed(Toolkit toolkit, Throwable error) {
        if (!(error instanceof Waiting.BusyException)) {
            failed(toolkit, error);
        }
        Outline note = new Outline();
        note.line(0, "(content not listed: " + Text.oneLine(error.getMessage()) + ")");
        return note;
    }

    public void check(final Object content, long timeoutMs) throws Exception {
        for (final Toolkit toolkit : active()) {
            toolkit.call(new Callable<Object>() {
                public Object call() {
                    toolkit.checkHost(content);
                    return null;
                }
            }, timeoutMs);
        }
    }

    public boolean shared() {
        return shared;
    }

    public String focusIn(final Object content) {
        final Toolkit toolkit = owner(content);
        try {
            return toolkit.call(new Callable<String>() {
                public String call() {
                    return toolkit.focusIn(content);
                }
            }, CHECK_TIMEOUT_MS);
        } catch (Exception e) {
            return null; // busy, or gone meanwhile: only the words of a message
        }
    }

    /** From a request thread: {@link Toolkit#screenshot}; what other toolkits show inside it is up to date. */
    BufferedImage screenshot(Toolkit toolkit, Object element, String ref) throws Exception {
        for (Toolkit other : active()) {
            if (other != toolkit) {
                try {
                    other.refresh();
                } catch (Throwable e) {
                    failed(other, e);
                }
            }
        }
        return toolkit.screenshot(element, ref);
    }

    public void enter(Object content, int[] at, boolean focus, long timeoutMs) throws Exception {
        for (Toolkit toolkit : active()) {
            if (!toolkit.owns(content)) {
                toolkit.enterHost(content, at, focus, timeoutMs);
                used = toolkit;
            }
        }
    }

    // ---------------------------------------------------------------- what all of them are asked

    void watchErrors() {
        ErrorMonitor.get().check();
        List<Toolkit> of = active();
        for (Toolkit toolkit : of) {
            try {
                toolkit.watchErrors();
            } catch (RuntimeException e) {
                if (of.size() == 1) {
                    throw e;
                }
                failed(toolkit, e);
            } catch (Error e) {
                if (of.size() == 1) {
                    throw e;
                }
                failed(toolkit, e);
            }
        }
    }

    String windowTitles() throws Exception {
        List<Toolkit> of = active();
        StringBuilder sb = new StringBuilder();
        Waiting.BusyException busy = null;
        for (final Toolkit toolkit : of) {
            String titles;
            try {
                titles = toolkit.call(new Callable<String>() {
                    public String call() {
                        return toolkit.windowTitles();
                    }
                }, PING_TIMEOUT_MS);
            } catch (Waiting.BusyException e) {
                busy = e;
                continue;
            } catch (Throwable e) {
                if (of.size() == 1) {
                    throw e instanceof Exception ? (Exception) e : new RuntimeException(e);
                }
                failed(toolkit, e);
                continue;
            }
            if (titles.length() > 0) {
                sb.append(sb.length() > 0 ? ", " : "").append(titles);
            }
        }
        // "no windows" is not to be said of an application whose windows could not be asked for
        if (sb.length() == 0 && busy != null) {
            throw busy;
        }
        return sb.toString();
    }

    /** A snapshot: the text of the answer, and what of it can be relied on. */
    static final class Snapshot {
        final String text;
        /** The text without the notes about toolkits that did not answer, with the lines that were left out of it. */
        final String listed;
        /** Whether everything on screen is listed, so that what is missing is gone. */
        final boolean complete;

        Snapshot(String text, String listed, boolean complete) {
            this.text = text;
            this.listed = listed;
            this.complete = complete;
        }
    }

    Snapshot snapshot(Map<String, String> params) throws Exception {
        final Integer maxRows = params.get("maxRows") == null ? null : Integer.valueOf(params.get("maxRows"));
        final boolean expandMenus = "true".equalsIgnoreCase(params.get("expandMenus"));
        final String windowRef = params.get("window");
        final List<Toolkit> of = active();
        if (of.size() > 1 && Text.isBlank(windowRef)) {
            return everySnapshot(of, maxRows, expandMenus);
        }
        final Toolkit toolkit;
        final String target;
        if (of.size() > 1) {
            // a locator is resolved here: on a UI thread the other toolkits could not be asked
            Map<String, String> window = new HashMap<String, String>();
            window.put("ref", windowRef);
            toolkit = forRequest(window);
            target = window.get("ref");
        } else {
            toolkit = of.get(0);
            target = windowRef;
        }
        Outline outline = toolkit.call(new Callable<Outline>() {
            public Outline call() throws Exception {
                Object only = null;
                if (!Text.isBlank(target)) {
                    only = locators(Collections.singletonList(toolkit)).now(target.trim());
                    if (!toolkit.isWindow(only)) {
                        throw new IllegalArgumentException(windowRef + " is not a window ref");
                    }
                }
                return toolkit.snapshot(only, true, maxRows, expandMenus);
            }
        }, SNAPSHOT_TIMEOUT_MS);
        boolean complete = embed(outline, maxRows, expandMenus, false, 0);
        String text = outline.text().toString();
        return new Snapshot(unserved(text) + text, text + outline.leftOut(), complete);
    }

    /** "No windows" would be wrong while the application has JavaFX and the adapter for it failed to start. */
    private String unserved(String text) {
        return javaFx == null || javaFx.failure() == null || !Toolkit.NO_WINDOWS.equals(text) ? ""
                : "NOTE: the application's JavaFX windows cannot be listed: " + javaFx.failure() + "\n";
    }

    /** Each toolkit's windows, one after the other; one that is busy or fails does not hide the others. */
    private Snapshot everySnapshot(List<Toolkit> of, final Integer maxRows, final boolean expandMenus)
            throws Exception {
        StringBuilder sb = new StringBuilder();
        StringBuilder leftOut = new StringBuilder();
        StringBuilder notes = new StringBuilder();
        Waiting.BusyException busy = null;
        int answered = 0;
        boolean complete = true;
        for (final Toolkit toolkit : of) {
            try {
                Outline outline = toolkit.call(new Callable<Outline>() {
                    public Outline call() {
                        return toolkit.snapshot(null, true, maxRows, expandMenus);
                    }
                }, SNAPSHOT_TIMEOUT_MS);
                complete &= embed(outline, maxRows, expandMenus, false, 0);
                answered++;
                String part = outline.text().toString();
                if (!Toolkit.NO_WINDOWS.equals(part)) {
                    sb.append(part);
                }
                leftOut.append(outline.leftOut());
            } catch (Waiting.BusyException e) {
                busy = e;
                complete = false;
                notes.append("NOTE: ").append(e.getMessage()).append("; its windows are not listed.\n");
            } catch (Throwable e) {
                failed(toolkit, e);
                complete = false;
                notes.append("NOTE: windows of one UI toolkit could not be listed: ")
                        .append(Text.oneLine(e.toString())).append("\n");
            }
        }
        if (answered == 0 && busy != null) {
            throw busy;
        }
        if (sb.length() == 0 && notes.length() == 0) {
            sb.append(Toolkit.NO_WINDOWS);
        }
        String listed = sb.toString();
        return new Snapshot(notes + listed, listed + leftOut, complete);
    }

    /**
     * What a locator (or ref) stands for right now: its ref, then its part of the snapshot. A locator that
     * matches nothing is waited for, up to timeoutMs.
     */
    String locate(Map<String, String> params) throws Exception {
        final String target = params.get("ref");
        if (Text.isBlank(target)) {
            throw new IllegalArgumentException("Missing parameter: ref");
        }
        if (Locators.isRef(target)) {
            throw new IllegalArgumentException("locate takes a locator such as button \"Save\", not a ref");
        }
        final String locator = target.trim();
        final String[] value = new String[1];
        List<Toolkit> of = active();
        final boolean only = of.size() == 1;
        final Locators locators = locators(of);
        Waiting.UiThread ui = only ? of.get(0) : Waiting.CALLER;
        Locators.Found found = Waiting.whenUsable(ui, params, new StringBuilder(), new Callable<Locators.Found>() {
            public Locators.Found call() throws Exception {
                final Locators.Found f = locators.find(locator);
                final Toolkit toolkit = owner(f.element);
                Callable<String> text = new Callable<String>() {
                    public String call() {
                        return toolkit.exactText(f.element);
                    }
                };
                value[0] = only ? text.call() : toolkit.call(text, CHECK_TIMEOUT_MS);
                return f;
            }
        });
        return "ref=" + refs.refFor(found.element)
                + (value[0] == null ? "" : " value=" + URLEncoder.encode(value[0], "UTF-8"))
                + "\n" + found.text;
    }

    // ---------------------------------------------------------------- dialog=<button>

    /**
     * Runs an action; with the parameter dialog=<button>, a modal dialog that the action opens
     * (within a few seconds) is answered with that button, and its message is reported.
     */
    Result answering(Map<String, String> p, Callable<Result> action) throws Exception {
        if (active().size() > 1) {
            Object target = resolveInPlace(p, "ref");
            used = target == null ? used : owner(target);
        }
        final String answer = p.get("dialog");
        if (Text.isBlank(answer)) {
            return action.call();
        }
        final Map<Toolkit, Object> before = new HashMap<Toolkit, Object>();
        for (Toolkit toolkit : active()) {
            before.put(toolkit, modal(toolkit));
        }
        Result result = action.call();
        if (result.failed || !result.settled) {
            return result;
        }
        try {
            return answer(result, answer, before);
        } catch (Exception e) {
            // the action itself happened: say so, so that it is not repeated
            return new Result(result.message + "\nThe dialog could not be answered: " + e.getMessage(), true, true);
        }
    }

    private Object modal(final Toolkit toolkit) throws Exception {
        try {
            return toolkit.call(new Callable<Object>() {
                public Object call() {
                    return toolkit.modal();
                }
            }, CHECK_TIMEOUT_MS);
        } catch (Waiting.BusyException e) {
            if (active().size() == 1) {
                throw e;
            }
            return null;
        } catch (Exception e) {
            if (active().size() == 1) {
                throw e;
            }
            failed(toolkit, e);
            return null;
        } catch (LinkageError e) {
            if (active().size() == 1) {
                throw e;
            }
            failed(toolkit, e);
            return null;
        }
    }

    private Result answer(Result result, String answer, Map<Toolkit, Object> before) throws Exception {
        long deadline = System.currentTimeMillis() + DIALOG_WAIT_MS;
        Toolkit of = null;
        Object opened = null;
        while (true) {
            begin(); // the action may have brought a toolkit into use
            for (Toolkit toolkit : active()) {
                Object modal = modal(toolkit);
                if (modal != null && modal != before.get(toolkit)) {
                    of = toolkit;
                    opened = modal;
                    break;
                }
            }
            if (opened != null) {
                break;
            }
            if (System.currentTimeMillis() > deadline) {
                return new Result(result.message + "\nNo dialog opened within " + DIALOG_WAIT_MS
                        + " ms, so nothing was answered with " + Text.quote(answer) + ".", true, true);
            }
            Waiting.sleep(POLL_MS);
        }
        Map<String, String> reply = new HashMap<String, String>();
        reply.put("ref", refs.refFor(opened));
        reply.put("button", answer);
        Result answered = of.handleDialog(reply);
        return new Result(result.message + "\n" + answered.message, answered.settled, answered.failed);
    }
}
