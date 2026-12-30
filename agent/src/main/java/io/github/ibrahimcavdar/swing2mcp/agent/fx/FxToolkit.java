package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.FxLoader;
import io.github.ibrahimcavdar.swing2mcp.agent.Locators;
import io.github.ibrahimcavdar.swing2mcp.agent.Outline;
import io.github.ibrahimcavdar.swing2mcp.agent.RefRegistry;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Toolkit;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TreeItem;
import javafx.stage.Window;

import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * JavaFX, as the core sees it. Created by {@link FxLoader} by name, once per copy of JavaFX in the JVM; all
 * static state of this package therefore belongs to one copy.
 */
public final class FxToolkit implements Toolkit {

    private static final long SCREENSHOT_TIMEOUT_MS = 5000;

    private final RefRegistry refs;
    private final FxActions actions;
    private final FxItems items;
    private final FxMenus menus;
    private final FxDialogs dialogs;
    private final FxDrags drags;

    public FxToolkit(RefRegistry refs, Toolkit.Hosts hosts, FxLoader.Modules modules) {
        this.refs = refs;
        FxNaming.openWith(modules);
        FxEmbedding.hosts(hosts);
        Locators locators = new Locators(refs, this, new Locators.Source() {
            public List<Outline.Entry> entries() {
                return FxToolkit.this.entries(null).entries();
            }
        });
        this.actions = new FxActions(locators);
        this.items = new FxItems(locators);
        this.menus = new FxMenus(locators);
        this.dialogs = new FxDialogs(locators);
        this.drags = new FxDrags(locators);
        for (String missing : FxInternals.missing()) {
            System.err.println("[swing2mcp] this JavaFX lacks something: " + missing);
        }
    }

    public <T> T call(Callable<T> task, long timeoutMs) throws Exception {
        return FxThread.call(task, timeoutMs);
    }

    /** Also once JavaFX has ended, to say so, unless the application goes on with Swing windows. */
    public boolean present() {
        return FxThread.isRunning() || FxThread.hasEnded() && !hasSwingWindows();
    }

    private static boolean hasSwingWindows() {
        try {
            return java.awt.Window.getWindows().length > 0;
        } catch (LinkageError e) { // no java.desktop here
            return false;
        }
    }

    public boolean owns(Object element) {
        return element instanceof Node || element instanceof Window || element instanceof Scene
                || element instanceof MenuItem || element instanceof Tab || element instanceof TreeItem
                || element instanceof TableColumnBase || element instanceof FxDialogs.Native;
    }

    public boolean isElementClass(Class<?> type) {
        return FxBeans.isElementClass(type);
    }

    public boolean isPlatformClass(Class<?> type) {
        return FxNaming.isPlatformClass(type);
    }

    public void watchErrors() {
        FxThread.watchErrors();
    }

    public String windowTitles() {
        StringBuilder t = new StringBuilder();
        for (Window window : FxWindows.stages()) {
            t.append(t.length() > 0 ? ", " : "").append(Text.quote(FxWindows.title(window)));
        }
        return t.toString();
    }

    public Object modal() {
        Object system = FxDialogs.openNative();
        return system != null ? system : FxWindows.modal();
    }

    public int front() {
        return modal() != null ? MODAL : FxWindows.focused() != null ? ACTIVE
                : FxWindows.stages().isEmpty() ? NOTHING : WINDOW;
    }

    public Object keyWindow() {
        return FxWindows.targetWindow();
    }

    public boolean isWindow(Object element) {
        return element instanceof Window;
    }

    public Outline snapshot(Object root, boolean focused, Integer maxRows, boolean expandMenus) {
        return write(new FxSnapshot(refs, maxRows, expandMenus, false), root);
    }

    public Outline entries(Object root) {
        return write(new FxSnapshot(refs, null, true, true), root);
    }

    private static Outline write(FxSnapshot snapshot, Object root) {
        return root == null || root instanceof Window ? snapshot.windows((Window) root)
                : snapshot.content(root instanceof Scene ? ((Scene) root).getRoot() : (Node) root);
    }

    /** A SwingNode shows Swing content; a user cannot use that while the node is disabled, hidden or blocked. */
    public void checkHost(Object content) {
        FxEmbedding.check(content);
    }

    public void enterHost(Object content, int[] at, boolean focus, long timeoutMs) throws Exception {
        FxEmbedding.enterHost(content, at, focus, timeoutMs);
    }

    public String focusIn(Object content) {
        Node owner = content instanceof Scene ? ((Scene) content).getFocusOwner() : null;
        return owner == null ? null : FxSteps.describe(owner) + Keys.valueNote(owner);
    }

    public void refresh() throws Exception {
        FxEmbedding.repaint();
    }

    public String exactText(Object element) {
        return element instanceof Node && FxLookalikes.isText((Node) element) && !FxText.isPassword(element)
                ? FxLookalikes.text((Node) element) : null;
    }

    public String read(Object element, Map<String, String> params) {
        return FxItems.read(element, params);
    }

    public String cell(Object element, Map<String, String> params) {
        return FxItems.cell(element, params);
    }

    public BufferedImage screenshot(final Object element, final String ref) throws Exception {
        FxEmbedding.repaint();
        return FxThread.call(new Callable<BufferedImage>() {
            public BufferedImage call() {
                return image(element, ref);
            }
        }, SCREENSHOT_TIMEOUT_MS);
    }

    private static BufferedImage image(Object element, String ref) {
        Object target = element instanceof Scene ? ((Scene) element).getWindow() : element;
        if (target == null) {
            target = FxScreenshots.defaultTarget();
            if (target == null) {
                throw new IllegalArgumentException("No visible window to capture");
            }
        }
        if (target instanceof MenuItem) {
            Node shown = FxInternals.nodeOf((MenuItem) target);
            if (shown == null || !FxWindows.isShown(shown)) {
                throw new IllegalArgumentException(ref + " is not visible: its menu is closed");
            }
            return FxScreenshots.render(shown);
        }
        if (target instanceof Window && ((Window) target).isShowing()) {
            return FxScreenshots.render((Window) target);
        }
        if (target instanceof Node && FxWindows.isShown((Node) target)) {
            return FxScreenshots.render((Node) target);
        }
        throw new IllegalArgumentException(target instanceof Window || target instanceof Node
                ? ref + " is not visible" : ref + " cannot be captured alone; take a screenshot of what contains it");
    }

    /** An action on content that a Swing window shows needs the Swing component around it first. */
    private String enter(Map<String, String> params, boolean mouse, boolean focus) throws Exception {
        String ref = params.get("ref");
        Object element = Text.isBlank(ref) ? null : refs.resolve(ref.trim());
        return element == null ? "" : FxEmbedding.enter(element, params, mouse, focus);
    }

    public Result click(Map<String, String> params) throws Exception {
        return FxEmbedding.with(enter(params, true, true), actions.click(params));
    }

    public Result hover(Map<String, String> params) throws Exception {
        return FxEmbedding.with(enter(params, true, false), actions.hover(params));
    }

    public Result type(Map<String, String> params) throws Exception {
        return FxEmbedding.with(enter(params, false, true), actions.type(params));
    }

    public Result select(Map<String, String> params) throws Exception {
        return FxEmbedding.with(enter(params, false, true), items.select(params));
    }

    public Result pressKey(Map<String, String> params) throws Exception {
        return FxEmbedding.with(enter(params, false, true), actions.pressKey(params));
    }

    public Result expand(Map<String, String> params) throws Exception {
        return FxEmbedding.with(enter(params, false, true), items.expand(params));
    }

    public Result selectMenu(Map<String, String> params) throws Exception {
        return FxEmbedding.with(enter(params, false, true), menus.select(params));
    }

    public Result drag(Map<String, String> params) throws Exception {
        return FxEmbedding.with(enter(params, false, true), drags.drag(params));
    }

    public Result handleDialog(Map<String, String> params) throws Exception {
        return dialogs.handle(params);
    }

    public String beanWords() {
        return FxBeans.WORDS;
    }

    public String beanKind(Class<?> type) {
        return FxBeans.kind(type);
    }

    public boolean isShowing(Object bean) {
        return FxBeans.isShowing(bean);
    }

    public Result openBean(String name, Callable<Object> bean) throws Exception {
        return FxBeans.open(name, bean);
    }

    public List<Object> searchRoots() {
        return FxBeans.searchRoots();
    }

    public List<Object> searchChildren(Object object) {
        return FxBeans.searchChildren(object);
    }

    public Method initMethod(Class<?> type) {
        return FxRebuilder.initMethod(type);
    }

    public Result rebuild(String description, Set<Class<?>> types, List<Object> explicit, List<String> rebuilt)
            throws Exception {
        return FxRebuilder.rebuild(refs, description, types, explicit, rebuilt);
    }
}
