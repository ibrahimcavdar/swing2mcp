package io.github.ibrahimcavdar.swing2mcp.agent.swing;

import io.github.ibrahimcavdar.swing2mcp.agent.ErrorMonitor;
import io.github.ibrahimcavdar.swing2mcp.agent.Locators;
import io.github.ibrahimcavdar.swing2mcp.agent.Outline;
import io.github.ibrahimcavdar.swing2mcp.agent.RefRegistry;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Toolkit;

import javax.swing.JPasswordField;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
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

    private final RefRegistry refs;
    private final Actions actions;
    private final Drags drags;
    private volatile boolean hadWindow;

    public SwingToolkit(RefRegistry refs) {
        this.refs = refs;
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
        if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() != null) {
            return ACTIVE;
        }
        return SnapshotBuilder.showingWindows().isEmpty() ? NOTHING : WINDOW;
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

    public Outline snapshot(Object window, Integer maxRows, boolean expandMenus) {
        SnapshotBuilder.Options options = new SnapshotBuilder.Options();
        if (maxRows != null) {
            options.maxRows = maxRows;
        }
        options.expandMenus = expandMenus;
        SnapshotBuilder snapshot = new SnapshotBuilder(refs, options);
        snapshot.build(window(window));
        return snapshot.outline();
    }

    public Outline entries(Object root) {
        SnapshotBuilder.Options options = new SnapshotBuilder.Options();
        options.expandMenus = true; // items of closed menus can be clicked, so they can be found
        SnapshotBuilder snapshot = new SnapshotBuilder(refs, options).collectEntries();
        snapshot.build(window(root));
        return snapshot.outline();
    }

    /** Listing Swing content that another toolkit shows is not written yet. */
    private static Window window(Object root) {
        if (root != null && !(root instanceof Window)) {
            throw new UnsupportedOperationException("Swing content inside another toolkit cannot be listed");
        }
        return (Window) root;
    }

    /** No Swing component shows another toolkit's content to this adapter yet. */
    public void checkHost(Object content) {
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

    public String read(Object element, Map<String, String> params) {
        return Items.read((Component) element, params);
    }

    public String cell(Object element, Map<String, String> params) {
        return Items.cell((Component) element, params);
    }

    public BufferedImage screenshot(Object element, String ref) {
        Component target = (Component) element;
        if (target == null) {
            target = Screenshots.defaultTarget();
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
        return actions.click(params);
    }

    public Result hover(Map<String, String> params) throws Exception {
        return actions.hover(params);
    }

    public Result type(Map<String, String> params) throws Exception {
        return actions.type(params);
    }

    public Result select(Map<String, String> params) throws Exception {
        return actions.select(params);
    }

    public Result pressKey(Map<String, String> params) throws Exception {
        return actions.pressKey(params);
    }

    public Result expand(Map<String, String> params) throws Exception {
        return actions.expand(params);
    }

    public Result selectMenu(Map<String, String> params) throws Exception {
        return actions.selectMenu(params);
    }

    public Result drag(Map<String, String> params) throws Exception {
        return drags.drag(params);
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
