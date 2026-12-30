package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Locators;
import io.github.ibrahimcavdar.swing2mcp.agent.MenuPaths;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.NotReady;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.Stopped;

import javafx.collections.ObservableList;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.MouseButton;
import javafx.stage.PopupWindow;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * select_menu, and clicks on items of closed menus: menu bars, context menus and menu buttons.
 *
 * <p>Menus are opened level by level, and an item is looked for only when its menu is open, so that code which
 * fills or enables items on opening has run. The menus of a menu bar open with {@code Menu.show()}: a click
 * on their title does nothing while the window is not the active one. A submenu opens when the mouse is over
 * it (show() does not open its popup). The item itself is clicked: only a click toggles check items and
 * closes the menus, and {@code MenuItem.fire()} would run a disabled one.
 *
 * <p>A window can have several menu bars, as a menu bar is a node like any other. Without a ref the path is
 * looked for in the main one, at the top of the window, then in the others; a ref means the nearest one.
 */
final class FxMenus {

    private static final int MAX_DEPTH = 1000;
    private static final int MAX_TURNS = 8;
    private static final double NOTCH = 40;

    private final Locators locators;

    FxMenus(Locators locators) {
        this.locators = locators;
    }

    /** Where a path begins: a MenuBar, a MenuButton or an open ContextMenu; null is not found yet. */
    private static final class Root {
        Object menu;

        List<? extends MenuItem> items() {
            return menu instanceof MenuBar ? ((MenuBar) menu).getMenus()
                    : menu instanceof MenuButton ? ((MenuButton) menu).getItems() : ((ContextMenu) menu).getItems();
        }

        String words() {
            return menu instanceof MenuBar ? "the menu bar" : menu instanceof MenuButton
                    ? "the menu of " + FxText.of((MenuButton) menu) : "the context menu";
        }

        Window window() {
            return menu instanceof ContextMenu ? FxWindows.base((ContextMenu) menu)
                    : FxWindows.windowOf((Node) menu);
        }

        void close() {
            if (menu instanceof MenuBar) {
                for (Menu open : ((MenuBar) menu).getMenus()) {
                    open.hide();
                }
            } else if (menu instanceof MenuButton) {
                ((MenuButton) menu).hide();
            } else {
                ((ContextMenu) menu).hide();
            }
        }
    }

    // ---------------------------------------------------------------- the two ways in

    Result select(final Map<String, String> p) throws Exception {
        final String[] parts = MenuPaths.parts(p.get("path") == null ? "" : p.get("path"));
        final Object element = Text.isBlank(p.get("ref")) ? null : locators.resolve(p.get("ref").trim(), p);
        final boolean context = "true".equalsIgnoreCase(p.get("context"));
        final Pointer.Aim aim = context && element != null
                ? FxActions.aim(element, Collections.<String, String>emptyMap()) : null;
        final Root root = new Root();
        StringBuilder waited = new StringBuilder();
        String notes = "";
        FxSteps.whenUsable(element instanceof Node ? (Node) element : null, p, waited, new Callable<Object>() {
            public Object call() {
                if (aim != null) {
                    aim.spot();
                    return null;
                }
                if (element instanceof Node) {
                    FxSteps.ensureUsable((Node) element);
                } else if (element instanceof Window) {
                    FxSteps.ensureNotBlocked((Window) element);
                }
                root.menu = context ? openContextMenu(FxWindows.targetWindow()) : menuFor(element, parts[0]);
                if (root.menu instanceof Node) {
                    ensureUsable((Node) root.menu);
                }
                return null;
            }
        });

        if (aim != null) {
            List<Runnable> steps = Pointer.click(aim, 1, MouseButton.SECONDARY, Keys.Modifiers.NONE);
            steps.add(new Runnable() {
                public void run() {
                    root.menu = openContextMenu(FxWindows.frameOf(element));
                    if (root.menu == null) {
                        throw new Stopped("Right-clicking " + FxSteps.describe(element)
                                + " did not open a context menu.");
                    }
                }
            });
            Result opened = FxSteps.perform("", steps, 0);
            if (opened.failed || !opened.settled) {
                return opened;
            }
            notes = opened.message;
        } else if (root.menu == null) {
            return stopped(new Runnable() {
                public void run() {
                    throw new Stopped(context ? "No context menu is open; give the ref of the component to right-click."
                            : "No menu bar in this window" + (element == null ? "" : " of " + FxSteps.describe(element))
                            + "; for a context menu pass context=true and the ref to right-click.");
                }
            });
        }
        waitForHost(root, p, waited);
        List<Object> path = new ArrayList<Object>();
        Collections.addAll(path, (Object[]) parts);
        return choose(root, path, parts, waited + "Selected menu " + Text.quote(MenuPaths.join(parts)), notes);
    }

    /** Clicks an item whose popup is closed, or the title of a menu, opening the menus above it first. */
    Result click(final MenuItem item, Map<String, String> p) throws Exception {
        final Root root = new Root();
        final List<Object> path = new ArrayList<Object>();
        StringBuilder waited = new StringBuilder();
        final String[] parts = FxSteps.whenUsable(null, p, waited, new Callable<String[]>() {
            public String[] call() {
                path.clear();
                List<String> names = new ArrayList<String>();
                MenuItem top = item;
                for (int i = 0; i < MAX_DEPTH; i++) {
                    path.add(0, top);
                    names.add(0, FxText.of(top));
                    if (top.getParentMenu() == null) {
                        break;
                    }
                    top = top.getParentMenu();
                }
                root.menu = ownerOf(top);
                if (root.menu == null) {
                    throw new NotReady(FxSteps.describe(item) + " is not visible", "; its menu is closed and not in a "
                            + "menu bar or menu button on screen. For a context menu use select_menu with context=true "
                            + "and the ref to right-click");
                }
                if (root.menu instanceof Node) {
                    ensureUsable((Node) root.menu);
                } else {
                    FxSteps.ensureNotBlocked(root.window());
                }
                return names.toArray(new String[0]);
            }
        });
        waitForHost(root, p, waited);
        boolean title = parts.length == 1 && root.menu instanceof MenuBar;
        return choose(root, path, parts, waited + (title ? "Clicked Menu " + Text.quote(parts[0])
                : "Selected menu " + Text.quote(MenuPaths.join(parts))), "");
    }

    /** A menu bar in a JFXPanel needs a panel that can take input, and that has the keyboard while its menu is open. */
    private static void waitForHost(Root root, Map<String, String> p, StringBuilder waited) throws Exception {
        waited.append(FxEmbedding.enter(root.menu, p, false, true));
    }

    // ---------------------------------------------------------------- going down the path

    /**
     * path holds what to choose at each level: an item, or the text of one; names are their texts. note is what
     * the result has to say besides, as are the messages of the steps, which begin with no description.
     */
    private Result choose(final Root root, List<Object> path, final String[] names, String description, String note)
            throws Exception {
        StringBuilder notes = new StringBuilder(note);
        for (int i = 0; i < path.size(); i++) {
            final int level = i;
            final Object wanted = path.get(i);
            final MenuItem[] found = new MenuItem[1];
            final MenuItem above = i == 0 ? null : (MenuItem) path.get(i - 1);
            List<Runnable> steps = new ArrayList<Runnable>();
            if (i == 0 && root.menu instanceof MenuButton) {
                steps.addAll(openButton(root));
            }
            steps.add(new Runnable() {
                public void run() {
                    found[0] = find(root, (Menu) above, wanted, names, level);
                }
            });
            Result looked = FxSteps.perform("", steps, 0);
            if (looked.failed || !looked.settled) {
                return notChosen(looked, names);
            }
            notes.append(looked.message);
            path.set(i, found[0]);

            boolean inBar = i == 0 && root.menu instanceof MenuBar;
            if (!inBar) {
                String unseen = scrollTo(found[0]);
                if (unseen != null) {
                    return new Result(unseen, true, true);
                }
            }
            boolean menu = found[0] instanceof Menu;
            Result done = FxSteps.perform("", inBar ? show(root, (Menu) found[0])
                    : menu ? Pointer.hover(aim(found[0]), 0, Keys.Modifiers.NONE)
                    : Pointer.click(aim(found[0]), 1, MouseButton.PRIMARY, Keys.Modifiers.NONE), 0);
            if (done.failed) {
                return done;
            }
            notes.append(done.message);
            if (!done.settled) {
                Result begun = new Result((menu ? "Opened menu " + Text.quote(MenuPaths.join(names, i + 1))
                        : description) + notes, false);
                return i < path.size() - 1 ? notChosen(begun, names) : begun;
            }
            if (menu) {
                Result open = ensureOpen(root, (Menu) found[0], MenuPaths.join(names, i + 1), inBar);
                if (open.failed || !open.settled) {
                    return i < path.size() - 1 ? notChosen(open, names) : open;
                }
                notes.append(open.message);
            }
        }
        return new Result(description + notes, true);
    }

    /** A busy application stopped the way through the menus: the caller must not take the item for chosen. */
    private static Result notChosen(Result result, String[] names) {
        return result.failed ? result : new Result(result.message + "\n" + Text.quote(MenuPaths.join(names))
                + " was not chosen; repeat it when the application answers again.", result.settled, false);
    }

    /** On the JavaFX thread: the item of an open menu (above null: of the first level), ready to be used. */
    private static MenuItem find(Root root, Menu above, Object wanted, String[] names, int level) {
        if (root.menu instanceof ContextMenu && !((ContextMenu) root.menu).isShowing()) {
            throw new Stopped("The context menu was closed.");
        }
        stopIfBlocked(root, names[level]);
        List<MenuItem> items = visible(above == null ? root.items() : above.getItems());
        MenuItem item = null;
        for (MenuItem candidate : items) {
            item = candidate == wanted ? candidate : item;
        }
        if (item == null) {
            try {
                item = items.get(indexOf(items, names[level],
                        level == 0 ? root.words() : MenuPaths.join(names, level)));
            } catch (IllegalArgumentException e) {
                root.close();
                throw new Stopped(e.getMessage() + ".");
            }
        }
        if (item.isDisable()) {
            root.close();
            throw new Stopped("Menu item " + Text.quote(MenuPaths.join(names, level + 1)) + " is disabled.");
        }
        if (!(item instanceof Menu) && level < names.length - 1) {
            root.close();
            throw new Stopped(Text.quote(MenuPaths.join(names, level + 1)) + " is not a menu; it has no "
                    + Text.quote(names[level + 1]) + ".");
        }
        return item;
    }

    /** Code that runs when a menu opens may ask something first. */
    private static void stopIfBlocked(Root root, String at) {
        Window modal = FxWindows.blockerOf(root.window());
        if (modal != null) {
            root.close();
            throw new Stopped("Stopped at " + Text.quote(at) + ": modal dialog "
                    + Text.quote(FxWindows.title(modal)) + " opened.");
        }
    }

    private static List<Runnable> show(final Root root, final Menu menu) {
        return Collections.<Runnable>singletonList(new Runnable() {
            public void run() {
                Window window = root.window();
                FxWindows.noteWindow(window);
                Keys.focus(window.getScene());
                if (menu.isShowing()) {
                    return;
                }
                closeMenus(window);
                try {
                    menu.show();
                } catch (Throwable e) {
                    FxSteps.uncaught(e);
                }
            }
        });
    }

    /** As the press on a title does with whatever menu is open. */
    private static void closeMenus(Window window) {
        for (MenuBar bar : bars(window)) {
            for (Menu open : bar.getMenus()) {
                open.hide();
            }
        }
        for (PopupWindow popup : FxWindows.popups(window)) {
            if (popup instanceof ContextMenu && popup.isShowing()) {
                Node owner = popup.getOwnerNode();
                if (owner instanceof MenuButton) {
                    ((MenuButton) owner).hide();
                } else {
                    popup.hide();
                }
            }
        }
    }

    /** The steps that click a menu button (of a split one the arrow) unless its menu is open. */
    private static List<Runnable> openButton(final Root root) {
        final MenuButton button = (MenuButton) root.menu;
        List<Runnable> steps = Pointer.click(new Pointer.Aim() {
            public Pointer.Spot spot() {
                FxSteps.ensureUsable(button);
                Node arrow = button.lookup(".arrow-button");
                return Pointer.at(arrow != null && FxWindows.isShown(arrow) ? arrow : button, null, null).spot();
            }
        }, 1, MouseButton.PRIMARY, Keys.Modifiers.NONE, new Callable<Boolean>() {
            public Boolean call() {
                return !button.isShowing();
            }
        });
        steps.add(new Runnable() {
            public void run() {
                if (!button.isShowing()) {
                    throw new Stopped("Clicking " + FxSteps.describe(button) + " did not open a menu.");
                }
            }
        });
        return steps;
    }

    /**
     * After the first try to open a menu. A submenu that was closed by a key while the mouse was over its item
     * opens only when the mouse comes back from elsewhere.
     */
    private static Result ensureOpen(final Root root, final Menu menu, final String path, boolean inBar)
            throws Exception {
        boolean[] state = check(menu);
        Result last = new Result("", true);
        if (!state[0] && !state[1] && !inBar) {
            Window popup = FxThread.call(new Callable<Window>() {
                public Window call() {
                    Node item = shownNode(menu);
                    return item == null ? null : FxWindows.windowOf(item);
                }
            }, FxThread.CHECK_TIMEOUT_MS);
            if (popup != null) {
                List<Runnable> steps = Pointer.hover(Pointer.in(popup, 1, 1), 0, Keys.Modifiers.NONE);
                steps.addAll(Pointer.hover(aim(menu), 0, Keys.Modifiers.NONE));
                last = FxSteps.perform("", steps, 0);
            }
            if (last.failed || !last.settled) {
                return last;
            }
            state = check(menu);
        }
        if (state[0]) {
            return last;
        }
        if (state[1]) {
            return new Result("\nMenu " + Text.quote(path) + " has no items.", true);
        }
        return stopped(new Runnable() {
            public void run() {
                stopIfBlocked(root, path);
                root.close();
                throw new Stopped("Menu " + Text.quote(path) + " did not open.");
            }
        });
    }

    /** Whether a menu shows an item, and whether it has none to show. */
    private static boolean[] check(final Menu menu) throws Exception {
        return FxThread.call(new Callable<boolean[]>() {
            public boolean[] call() {
                List<MenuItem> items = visible(menu.getItems());
                boolean open = false;
                for (MenuItem item : items) {
                    open |= shownNode(item) != null;
                }
                return new boolean[]{open, items.isEmpty()};
            }
        }, FxThread.CHECK_TIMEOUT_MS);
    }

    private static Result stopped(Runnable stop) {
        return FxSteps.perform("", stop);
    }

    // ---------------------------------------------------------------- items on screen

    /** The node to use the mouse on for an item whose popup is open; null if it is closed. */
    static Node shownNode(MenuItem item) {
        Node node = FxInternals.nodeOf(item);
        if (node == null || !FxWindows.isShown(node) || !(FxWindows.windowOf(node) instanceof PopupWindow)) {
            return null;
        }
        // the row around a node of the application's own takes no click
        Node content = item instanceof CustomMenuItem ? ((CustomMenuItem) item).getContent() : null;
        return content != null && content.getScene() == node.getScene() && FxWindows.isShown(content) ? content : node;
    }

    private static Pointer.Aim aim(final MenuItem item) {
        return new Pointer.Aim() {
            public Pointer.Spot spot() {
                Node node = shownNode(item);
                if (node == null) {
                    throw new NotReady(FxSteps.describe(item) + " is not visible", "; its menu is closed");
                }
                if (item.isDisable()) {
                    throw new NotReady(FxSteps.describe(item) + " is disabled");
                }
                return Pointer.at(node, null, null).spot();
            }
        };
    }

    /**
     * A menu higher than the screen shows only a part of its items: turns the wheel over it until item is in
     * view. Returns why that was not possible, or null.
     */
    private static String scrollTo(final MenuItem item) throws Exception {
        for (int i = 0; i <= MAX_TURNS; i++) {
            final Node[] over = new Node[1];
            Integer notches = FxThread.call(new Callable<Integer>() {
                public Integer call() {
                    Node node = shownNode(item);
                    return node == null ? 0 : notchesTo(node, item, over);
                }
            }, FxThread.CHECK_TIMEOUT_MS);
            if (notches == 0) {
                return null;
            }
            if (i < MAX_TURNS) {
                // no item in view at all: the menu is still being laid out
                List<Runnable> steps = over[0] == null ? new ArrayList<Runnable>()
                        : Pointer.hover(Pointer.at(over[0], null, null), notches, Keys.Modifiers.NONE);
                Result turned = FxSteps.perform("", steps, 0);
                if (turned.failed || !turned.settled) {
                    return turned.message;
                }
            }
        }
        return "The menu could not be scrolled to " + Text.quote(FxText.of(item)) + ".";
    }

    /** 0 if the item can be pointed at; else how far to turn the wheel, and over[0] gets an item to do it over. */
    private static int notchesTo(Node node, MenuItem item, Node[] over) {
        Bounds bounds = node.getLayoutBounds();
        Point2D middle = new Point2D((bounds.getMinX() + bounds.getMaxX()) / 2,
                (bounds.getMinY() + bounds.getMaxY()) / 2);
        if (!Pointer.isCutOff(node, middle)) {
            return 0;
        }
        List<? extends MenuItem> siblings = item.getParentMenu() != null ? item.getParentMenu().getItems()
                : item.getParentPopup() != null ? item.getParentPopup().getItems()
                : Collections.<MenuItem>emptyList();
        double center = node.getScene().getHeight() / 2;
        double best = Double.MAX_VALUE;
        for (MenuItem sibling : siblings) {
            Node shown = shownNode(sibling);
            if (shown == null || sibling instanceof CustomMenuItem) {
                continue;
            }
            Bounds area = shown.getLayoutBounds();
            Point2D point = new Point2D(area.getWidth() / 2, area.getHeight() / 2);
            // near the center: at the ends are the arrows, which scroll as long as the mouse is over them;
            // a menu only if there is nothing else, as the mouse would open it
            double distance = Math.abs(shown.localToScene(point, true).getY() - center)
                    + (sibling instanceof Menu ? 100000 : 0);
            if (distance < best && !Pointer.isCutOff(shown, point)) {
                best = distance;
                over[0] = shown;
            }
        }
        double away = node.localToScene(middle, true).getY() - center;
        int notches = Math.max(1, (int) Math.ceil(Math.abs(away) / NOTCH));
        return away < 0 ? -notches : notches;
    }

    // ---------------------------------------------------------------- menu bars and other owners

    private static List<MenuItem> visible(List<? extends MenuItem> items) {
        List<MenuItem> found = new ArrayList<MenuItem>();
        for (MenuItem item : items) {
            if (item != null && item.isVisible() && !(item instanceof SeparatorMenuItem)) {
                found.add(item);
            }
        }
        return found;
    }

    /** By the text on screen, or as the application wrote it, with the mark of its mnemonic. */
    private static int indexOf(List<MenuItem> items, String name, String where) {
        for (int i = 0; i < items.size(); i++) {
            if (name.equals(FxText.raw(items.get(i)))) {
                return i;
            }
        }
        return MenuPaths.find(texts(items), name, where);
    }

    private static List<String> texts(List<MenuItem> items) {
        List<String> texts = new ArrayList<String>();
        for (MenuItem item : items) {
            texts.add(FxText.of(item));
        }
        return texts;
    }

    /** The menu bar or menu button a path starts at; ref is what the caller named, or null. */
    private static Object menuFor(Object ref, String first) {
        if (ref instanceof MenuButton) {
            return ref;
        }
        if (ref instanceof MenuItem) {
            MenuItem top = (MenuItem) ref;
            for (int i = 0; i < MAX_DEPTH && top.getParentMenu() != null; i++) {
                top = top.getParentMenu();
            }
            return ownerOf(top);
        }
        if (ref instanceof Node) {
            Node at = (Node) ref;
            for (int i = 0; i < MAX_DEPTH && at != null; i++) {
                MenuBar bar = barIn(at, 0);
                if (bar != null) {
                    return bar;
                }
                at = FxWindows.container(at);
            }
        }
        List<MenuBar> bars = bars(ref == null ? FxWindows.targetWindow() : FxWindows.frameOf(ref));
        for (MenuBar bar : bars) {
            try {
                indexOf(visible(bar.getMenus()), first, "");
                return bar;
            } catch (IllegalArgumentException e) {
                // the next one
            }
        }
        return bars.isEmpty() ? null : bars.get(0);
    }

    /** The menu bar that belongs to a pane: one that lies in it, not inside a tab or another control. */
    static MenuBar barIn(Node node, int depth) {
        if (!FxWindows.isVisible(node) || depth > MAX_DEPTH) {
            return null;
        }
        if (node instanceof MenuBar) {
            return (MenuBar) node;
        }
        if (node instanceof Parent && !(node instanceof Control)) {
            for (Node child : ((Parent) node).getChildrenUnmodifiable()) {
                MenuBar found = barIn(child, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** All menu bars a window shows, the main one first. */
    private static List<MenuBar> bars(Window window) {
        List<MenuBar> bars = new ArrayList<MenuBar>();
        Node root = window == null || window.getScene() == null ? null : window.getScene().getRoot();
        if (root != null) {
            MenuBar main = barIn(root, 0);
            if (main != null) {
                bars.add(main);
            }
            collect(root, bars, 0);
        }
        return bars;
    }

    private static void collect(Node node, List<MenuBar> bars, int depth) {
        if (!FxWindows.isVisible(node) || depth > MAX_DEPTH) {
            return;
        }
        if (node instanceof MenuBar && !bars.contains(node)) {
            bars.add((MenuBar) node);
        }
        for (Node child : FxTree.children(node)) {
            collect(child, bars, depth + 1);
        }
    }

    /** The menu bar, menu button or open context menu that has an item at its first level, or null. */
    private static Object ownerOf(MenuItem top) {
        ContextMenu popup = top.getParentPopup();
        if (popup != null && popup.isShowing() && isContextMenu(popup)) {
            return popup;
        }
        for (Window window : FxInternals.windows()) {
            if (window.isShowing() && window.getScene() != null && window.getScene().getRoot() != null) {
                Object owner = ownerIn(window.getScene().getRoot(), top, 0);
                if (owner != null) {
                    return owner;
                }
            }
        }
        return null;
    }

    private static Object ownerIn(Node node, MenuItem top, int depth) {
        if (!FxWindows.isVisible(node) || depth > MAX_DEPTH) {
            return null;
        }
        ObservableList<? extends MenuItem> items = node instanceof MenuBar ? ((MenuBar) node).getMenus()
                : node instanceof MenuButton ? ((MenuButton) node).getItems() : null;
        if (items != null) {
            for (MenuItem item : items) {
                if (item == top) {
                    return node;
                }
            }
        }
        for (Node child : FxTree.children(node)) {
            Object owner = ownerIn(child, top, depth + 1);
            if (owner != null) {
                return owner;
            }
        }
        return null;
    }

    /** The context menu that is open now in a window, or null. */
    private static ContextMenu openContextMenu(Window window) {
        ContextMenu found = null;
        if (window != null) {
            for (PopupWindow popup : FxWindows.popups(FxWindows.base(window))) {
                if (popup instanceof ContextMenu && isContextMenu((ContextMenu) popup)) {
                    found = (ContextMenu) popup;
                }
            }
        }
        return found;
    }

    /** The popups of menus and menu buttons are of the same class. */
    private static boolean isContextMenu(ContextMenu popup) {
        return !(popup.getOwnerNode() instanceof MenuButton)
                && (popup.getItems().isEmpty() || popup.getItems().get(0).getParentMenu() == null);
    }

    /** On the JavaFX thread: as for keys, there may be no point in the middle that takes the mouse. */
    private static void ensureUsable(Node menus) {
        if (menus instanceof MenuBar && ((MenuBar) menus).isUseSystemMenuBar() && Keys.MAC) {
            throw new IllegalArgumentException("The menu bar of this window is the operating system's, at the top of "
                    + "the screen (useSystemMenuBar): its menus are no JavaFX menus and cannot be opened from here. "
                    + "Use press_key with an item's shortcut, or another way the window offers");
        }
        FxSteps.ensureUsableByKeys(menus);
    }
}
