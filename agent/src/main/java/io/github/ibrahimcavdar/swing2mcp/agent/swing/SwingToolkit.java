package io.github.ibrahimcavdar.swing2mcp.agent.swing;

import io.github.ibrahimcavdar.swing2mcp.agent.Args;
import io.github.ibrahimcavdar.swing2mcp.agent.ErrorMonitor;
import io.github.ibrahimcavdar.swing2mcp.agent.Locators;
import io.github.ibrahimcavdar.swing2mcp.agent.Outline;
import io.github.ibrahimcavdar.swing2mcp.agent.RefRegistry;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Toolkit;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting;

import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

/** Swing and AWT, as the core sees them. */
public final class SwingToolkit implements Toolkit {

    private static final long CHECK_TIMEOUT_MS = 3000;
    private static final long SCREENSHOT_TIMEOUT_MS = 5000;

    private final RefRegistry refs;
    private final Toolkit.Hosts hosts;
    private final Actions actions;
    private final Drags drags;
    private volatile boolean hadWindow;

    public SwingToolkit(RefRegistry refs, Toolkit.Hosts hosts) {
        this.refs = refs;
        this.hosts = hosts;
        Locators locators = new Locators(refs, this, new Locators.Source() {
            public List<Outline.Entry> entries() {
                return SwingToolkit.this.entries(null).entries();
            }
        });
        this.actions = new Actions(refs, locators);
        this.drags = new Drags(locators);
    }

    public <T> T call(Callable<T> task, long timeoutMs) throws Exception {
        return Edt.call(task, timeoutMs);
    }

    public boolean owns(Object element) {
        return element instanceof Component;
    }

    public boolean isElementClass(Class<?> type) {
        return Component.class.isAssignableFrom(type);
    }

    public boolean isPlatformClass(Class<?> type) {
        return Naming.isJdkClass(type);
    }

    public void watchErrors() {
        // A handler set on the UI thread itself would bypass the default handler.
        EventQueue.invokeLater(new Runnable() {
            public void run() {
                ErrorMonitor.get().checkCurrentThread();
            }
        });
    }

    public String windowTitles() {
        StringBuilder t = new StringBuilder();
        for (Window window : SnapshotBuilder.showingWindows()) {
            String title = window instanceof Frame ? ((Frame) window).getTitle()
                    : window instanceof Dialog ? ((Dialog) window).getTitle() : null;
            if (title != null) {
                t.append(t.length() > 0 ? ", " : "").append(Text.quote(title));
            }
        }
        return t.toString();
    }

    public Object modal() {
        return SnapshotBuilder.activeModalDialog();
    }

    public int front() {
        if (SnapshotBuilder.activeModalDialog() != null) {
            return MODAL;
        }
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        if (active != null && !SnapshotBuilder.isInsideOther(active)) {
            return ACTIVE;
        }
        return SnapshotBuilder.showingWindows().isEmpty() ? NOTHING : WINDOW;
    }

    public Object keyWindow() {
        return Keys.targetWindow();
    }

    public boolean isWindow(Object element) {
        return element instanceof Window;
    }

    public boolean present() {
        if (!hadWindow) {
            hadWindow = Window.getWindows().length > 0;
        }
        return hadWindow;
    }

    public Outline snapshot(Object window, boolean focused, Integer maxRows, boolean expandMenus) {
        SnapshotBuilder.Options options = new SnapshotBuilder.Options();
        if (maxRows != null) {
            options.maxRows = maxRows;
        }
        options.expandMenus = expandMenus;
        options.shared = hosts.shared();
        return write(new SnapshotBuilder(refs, options), window, focused);
    }

    public Outline entries(Object root) {
        SnapshotBuilder.Options options = new SnapshotBuilder.Options();
        options.expandMenus = true; // items of closed menus can be clicked, so they can be found
        return write(new SnapshotBuilder(refs, options).collectEntries(), root, true);
    }

    private static Outline write(SnapshotBuilder snapshot, Object root, boolean focused) {
        if (root == null || root instanceof Window) {
            snapshot.build((Window) root);
        } else if (root instanceof Component) {
            Component top = top((Component) root);
            if (top instanceof Window) { // else JavaFX has not put it on screen yet
                snapshot.inside((Window) top, focused);
            }
        } else {
            throw new IllegalArgumentException("the application's JavaFX cannot be read");
        }
        return snapshot.outline();
    }

    // ---------------------------------------------------------------- JavaFX in Swing and Swing in JavaFX

    /** For the JavaFX content of a JFXPanel: whether the panel can take input. */
    public void checkHost(Object content) {
        Component host = panelOf(content);
        if (host != null) {
            Actions.ensureUsable(host, false);
        }
    }

    public void enterHost(final Object content, final int[] at, final boolean focus, long timeoutMs) throws Exception {
        final Component panel = Edt.call(new Callable<Component>() {
            public Component call() {
                Component host = panelOf(content);
                if (host != null) {
                    Actions.ensureUsable(host, false);
                    if (at != null) {
                        Actions.reachable(host, new Point(at[0], at[1]));
                    }
                    if (focus) {
                        Keys.requestFocus(host);
                    }
                }
                return host;
            }
        }, timeoutMs);
        if (focus && panel != null) {
            Edt.call(new Callable<Object>() {
                public Object call() {
                    Component owner = Keys.focusOwner(Keys.windowOf(panel));
                    if (owner != panel) {
                        throw new IllegalArgumentException(Keys.focusRefused(panel, owner) + ".");
                    }
                    return null;
                }
            }, timeoutMs);
        }
    }

    /** The JFXPanel that shows a JavaFX scene, or null: the panel does not lead from the scene to itself. */
    private static Component panelOf(Object scene) {
        for (Window window : Window.getWindows()) {
            Component found = window.isShowing() ? panelOf(scene, window) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static Component panelOf(Object scene, Container in) {
        for (Component child : in.getComponents()) {
            Component found = SnapshotBuilder.sceneOf(child) == scene ? child
                    : child instanceof Container ? panelOf(scene, (Container) child) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static Component top(Component c) {
        Component at = c;
        while (at.getParent() != null) {
            at = at.getParent();
        }
        return at;
    }

    /**
     * Request threads only, before an action on Swing content that a JavaFX window shows: waits until a user
     * could use it there, and with focus gives it the keyboard. Returns the note about the wait, or "". For
     * everything else it does nothing. mouse tells that the action uses the mouse at the place p names.
     */
    private String enter(final Map<String, String> p, final boolean mouse, final boolean focus) throws Exception {
        Object target = Text.isBlank(p.get("ref")) ? null : refs.resolve(p.get("ref").trim());
        return enter(target, p, mouse, focus);
    }

    private String enter(Object target, final Map<String, String> p, final boolean mouse, final boolean focus)
            throws Exception {
        if (!(target instanceof Component) || !SnapshotBuilder.isInsideOther(top((Component) target))) {
            return "";
        }
        final Component c = (Component) target;
        StringBuilder waited = new StringBuilder();
        Waiting.whenUsable(new Waiting.UiThread() {
            public <T> T call(Callable<T> check, long timeoutMs) throws Exception {
                return check.call();
            }
        }, p, waited, new Callable<Object>() {
            public Object call() throws Exception {
                hosts.enter(c, mouse ? point(c, p) : null, focus, CHECK_TIMEOUT_MS);
                return null;
            }
        });
        return waited.toString();
    }

    /** The window keys without a ref go to, if it is Swing content of a JavaFX window; else null. */
    private static Window keyTarget() throws Exception {
        return !showsSwingInJavaFx() ? null : Edt.call(new Callable<Window>() {
            public Window call() {
                return Keys.targetWindow();
            }
        }, CHECK_TIMEOUT_MS);
    }

    private static boolean showsSwingInJavaFx() {
        for (Window window : Window.getWindows()) {
            if (SnapshotBuilder.isInsideOther(window)) {
                return true;
            }
        }
        return false;
    }

    /**
     * When the keyboard was last in a JavaFX window with Swing content, no Swing window is active. A button that
     * is pressed by key then activates its own window in the middle of the key stroke, which moves the focus and
     * loses the press; so the window is activated before the keys are sent.
     */
    private void activate(Map<String, String> p) throws Exception {
        if (!showsSwingInJavaFx()) {
            return;
        }
        final Object target = Text.isBlank(p.get("ref")) ? null : refs.resolve(p.get("ref").trim());
        Boolean asked = Edt.call(new Callable<Boolean>() {
            public Boolean call() {
                if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() != null) {
                    return false;
                }
                Window window = target instanceof Component ? Keys.windowOf((Component) target) : Keys.targetWindow();
                Component owner = Keys.focusOwner(window);
                if (owner == null || SnapshotBuilder.isInsideOther(window)) {
                    return false;
                }
                owner.requestFocus();
                return true;
            }
        }, CHECK_TIMEOUT_MS);
        if (asked) {
            Edt.flush(CHECK_TIMEOUT_MS);
        }
    }

    /** Where the mouse is needed, in the frame around c: x and y, or the row or item p names, or the middle. */
    private static int[] point(final Component c, final Map<String, String> p) throws Exception {
        return Edt.call(new Callable<int[]>() {
            public int[] call() {
                Actions.ensureUsable(c, false);
                Integer x = Args.optInt(p, "x");
                Integer y = Args.optInt(p, "y");
                Point at = x != null && y != null ? new Point(x, y) : null;
                if (at == null) {
                    Actions.Spot spot = Actions.itemSpot(c, Args.optInt(p, "row"), Items.column(c, p.get("col")),
                            Text.isBlank(p.get("value")) ? null : p.get("value"), true);
                    at = spot != null ? spot.point : new Point(c.getWidth() / 2, c.getHeight() / 2);
                }
                at = SwingUtilities.convertPoint(c, at, top(c));
                return new int[]{at.x, at.y};
            }
        }, CHECK_TIMEOUT_MS);
    }

    private static Result with(String waited, Result result) {
        return waited.length() == 0 ? result : new Result(waited + result.message, result.settled, result.failed);
    }

    /**
     * The whole text of a text component, for a caller that compares it: the snapshot shortens a long
     * value and writes a line break as \n, which cannot be told from a backslash and an n. Null for
     * other components and for password fields.
     */
    public String exactText(Object element) {
        if (!(element instanceof JTextComponent) || element instanceof JPasswordField) {
            return null;
        }
        JTextComponent text = (JTextComponent) element;
        try {
            return text.getDocument().getText(0, text.getDocument().getLength());
        } catch (Exception e) {
            return text.getText();
        }
    }

    public String focusIn(Object content) {
        Component top = content instanceof Component ? top((Component) content) : null;
        Component owner = top instanceof Window ? Keys.focusOwner((Window) top) : null;
        return owner == null ? null : Actions.describe(owner) + Actions.valueNote(owner);
    }

    public void refresh() {
        // Swing paints a JFXPanel when it paints what is around it
    }

    public String read(Object element, Map<String, String> params) {
        return Items.read((Component) element, params);
    }

    public String cell(Object element, Map<String, String> params) {
        return Items.cell((Component) element, params);
    }

    public BufferedImage screenshot(final Object element, final String ref) throws Exception {
        return Edt.call(new Callable<BufferedImage>() {
            public BufferedImage call() {
                return image(element, ref);
            }
        }, SCREENSHOT_TIMEOUT_MS);
    }

    private static BufferedImage image(Object element, String ref) {
        Component target = (Component) element;
        if (target == null) {
            target = Screenshots.defaultTarget();
            if (target != null && SnapshotBuilder.isInsideOther(target)) {
                List<Window> windows = SnapshotBuilder.showingWindows();
                target = windows.isEmpty() ? null : windows.get(0);
            }
            if (target == null) {
                throw new IllegalArgumentException("No visible window to capture");
            }
        } else {
            if (!target.isShowing()) {
                throw new IllegalArgumentException(ref + " is not visible");
            }
        }
        return Screenshots.render(target);
    }

    public Result click(Map<String, String> params) throws Exception {
        return with(enter(params, true, true), actions.click(params));
    }

    public Result hover(Map<String, String> params) throws Exception {
        return with(enter(params, true, false), actions.hover(params));
    }

    public Result type(Map<String, String> params) throws Exception {
        return with(enter(params, false, true), actions.type(params));
    }

    public Result select(Map<String, String> params) throws Exception {
        return with(enter(params, false, true), actions.select(params));
    }

    public Result pressKey(Map<String, String> params) throws Exception {
        String waited = Text.isBlank(params.get("ref")) ? enter(keyTarget(), params, false, true)
                : enter(params, false, true);
        activate(params);
        return with(waited, withFocusInside(actions.pressKey(params)));
    }

    /** Where the keyboard is in a JFXPanel, JavaFX knows. */
    private Result withFocusInside(Result result) throws Exception {
        if (result.failed || !result.settled || !hosts.shared()) {
            return result;
        }
        final String[] panel = new String[1];
        Object scene = Edt.call(new Callable<Object>() {
            public Object call() {
                Component owner = Keys.focusOwner();
                panel[0] = owner == null ? null : "\nFocus is now on " + Actions.describe(owner) + ".";
                return owner == null ? null : SnapshotBuilder.sceneOf(owner);
            }
        }, CHECK_TIMEOUT_MS);
        String inside = scene == null || !result.message.endsWith(panel[0]) ? null : hosts.focusIn(scene);
        return inside == null ? result : new Result(result.message.substring(0,
                result.message.length() - panel[0].length()) + "\nFocus is now on " + inside + ".", true, false);
    }

    public Result expand(Map<String, String> params) throws Exception {
        return with(enter(params, false, true), actions.expand(params));
    }

    public Result selectMenu(Map<String, String> params) throws Exception {
        return with(enter(params, false, true), actions.selectMenu(params));
    }

    public Result drag(Map<String, String> params) throws Exception {
        return with(enter(params, false, true), drags.drag(params));
    }

    public Result handleDialog(Map<String, String> params) throws Exception {
        return actions.handleDialog(params);
    }

    public String beanWords() {
        return "Swing window or panel";
    }

    public String beanKind(Class<?> type) {
        return SwingBeans.kind(type);
    }

    public boolean isShowing(Object bean) {
        return bean instanceof Component && ((Component) bean).isShowing();
    }

    public Result openBean(final String name, final Callable<Object> bean) throws Exception {
        Dialog modal = Edt.call(new Callable<Dialog>() {
            public Dialog call() {
                return SnapshotBuilder.activeModalDialog();
            }
        }, 3000);
        if (modal != null) {
            throw new IllegalArgumentException("Blocked by modal dialog " + Text.quote(modal.getTitle()) + "; close it first");
        }
        final String[] outcome = new String[1];
        final String description = "Opened Spring bean " + Text.quote(name);
        Result result = Actions.perform(description, new Runnable() {
            public void run() {
                try {
                    outcome[0] = SwingBeans.show(bean.call(), name);
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        // A modal window bean is still "opening" (nested loop) when perform returns, so outcome may be unset.
        return outcome[0] == null ? result
                : new Result(outcome[0] + result.message.substring(description.length()), result.settled);
    }

    public List<Object> searchRoots() {
        return Arrays.<Object>asList((Object[]) Window.getWindows());
    }

    public List<Object> searchChildren(Object object) {
        if (!(object instanceof Container)) {
            return Collections.emptyList();
        }
        return Arrays.<Object>asList((Object[]) ((Container) object).getComponents());
    }

    public Method initMethod(Class<?> type) {
        return Rebuilder.findInitMethod(type);
    }

    public Result rebuild(String description, final Set<Class<?>> types, final List<Object> explicit,
                          final List<String> rebuilt) throws Exception {
        final List<Component> targets = new ArrayList<Component>();
        for (Object element : explicit) {
            targets.add((Component) element);
        }
        return Actions.perform(description, new Runnable() {
            public void run() {
                rebuilt.addAll(Rebuilder.rebuildAll(refs, types, targets));
                for (Window window : Window.getWindows()) {
                    window.repaint();
                }
            }
        });
    }
}
