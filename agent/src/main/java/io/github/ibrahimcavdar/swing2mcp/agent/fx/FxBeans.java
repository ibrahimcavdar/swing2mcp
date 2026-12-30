package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;

import javafx.collections.ObservableList;
import javafx.event.EventHandler;
import javafx.event.EventTarget;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SubScene;
import javafx.scene.control.Accordion;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.Dialog;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Spring beans that are windows, scenes or nodes, and where the search for the Spring context goes. In a Swing
 * application the objects behind the screen are found through the fields of its frames and panels. A JavaFX
 * screen is seldom a class of the application's: what it belongs to is found through its event handlers (the
 * controller of an FXML screen, too) and through the Application object.
 */
final class FxBeans {

    static final String WORDS = "JavaFX window, scene or node";

    private static final int MAX_DEPTH = 500;
    private static final int MAX_NODES = 10000;
    private static final int MAX_ITEMS = 200;

    private FxBeans() {
    }

    static boolean isElementClass(Class<?> type) {
        return Window.class.isAssignableFrom(type) || Scene.class.isAssignableFrom(type)
                || Node.class.isAssignableFrom(type) || Dialog.class.isAssignableFrom(type);
    }

    static String kind(Class<?> type) {
        return Dialog.class.isAssignableFrom(type) ? "window:dialog" : Window.class.isAssignableFrom(type) ? "window"
                : Scene.class.isAssignableFrom(type) ? "scene" : Parent.class.isAssignableFrom(type) ? "panel" : "component";
    }

    static boolean isShowing(Object bean) {
        return bean instanceof Window ? ((Window) bean).isShowing()
                : bean instanceof Scene ? ((Scene) bean).getWindow() != null && ((Scene) bean).getWindow().isShowing()
                : bean instanceof Dialog ? ((Dialog<?>) bean).isShowing()
                : bean instanceof Node && FxWindows.isShown((Node) bean);
    }

    // ---------------------------------------------------------------- opening

    static Result open(final String name, final Callable<Object> bean) throws Exception {
        Window modal = FxThread.call(new Callable<Window>() {
            public Window call() {
                return FxWindows.modal();
            }
        }, FxThread.CHECK_TIMEOUT_MS);
        if (modal != null) {
            throw new IllegalArgumentException("Blocked by modal dialog " + Text.quote(FxWindows.title(modal))
                    + "; close it first");
        }
        final String[] outcome = new String[1];
        final String description = "Opened Spring bean " + Text.quote(name);
        Result result = FxSteps.perform(description, new Runnable() {
            public void run() {
                try {
                    outcome[0] = show(bean.call(), name);
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        return outcome[0] == null ? result
                : new Result(outcome[0] + result.message.substring(description.length()), result.settled);
    }

    /** On the JavaFX thread. Returns what was done, for the reply. */
    private static String show(Object bean, String name) {
        if (bean instanceof Dialog) {
            Dialog<?> dialog = (Dialog<?>) bean;
            if (dialog.isShowing()) {
                front(dialog.getDialogPane().getScene().getWindow());
                return "Bean " + Text.quote(name) + " was already open; brought it to front";
            }
            dialog.show(); // not showAndWait: nobody is there to take its answer
            return "Opened window bean " + Text.quote(name);
        }
        if (bean instanceof Window) {
            return show((Window) bean, name);
        }
        if (bean instanceof Scene) {
            Scene scene = (Scene) bean;
            Window window = scene.getWindow();
            if (window != null && window.isShowing()) {
                front(window);
                return "Bean " + Text.quote(name) + " is already on screen";
            }
            if (window != null) {
                return show(window, name);
            }
            return "Opened scene bean " + Text.quote(name) + " in a new frame " + Text.quote(newFrame(name, scene, null));
        }
        Node node = (Node) bean;
        if (FxWindows.isShown(node)) {
            front(FxWindows.windowOf(node));
            return "Bean " + Text.quote(name) + " is already on screen";
        }
        List<Object> around = around(node);
        if (!around.isEmpty() || node.getParent() != null || node.getScene() != null) {
            // Already part of the UI but hidden, e.g. in another tab: select that tab.
            boolean tab = false;
            boolean pane = false;
            for (Object container : around) {
                if (container instanceof Tab && !((Tab) container).isSelected()) {
                    ((Tab) container).getTabPane().getSelectionModel().select((Tab) container);
                    tab = true;
                } else if (container instanceof TitledPane && !((TitledPane) container).isExpanded()) {
                    ((TitledPane) container).setExpanded(true);
                    pane = true;
                }
            }
            return "Bean " + Text.quote(name) + (tab ? " was in a hidden tab; selected it"
                    : pane ? " was in a collapsed pane; expanded it"
                    : " is part of a screen that is not visible; it was not moved");
        }
        // Not the root of the scene: a root could not be added to the application's own screen later.
        BorderPane box = new BorderPane(node);
        Scene scene = new Scene(box);
        Window used = FxWindows.targetWindow();
        if (used != null && used.getScene() != null) {
            // the look that screens of the application have
            scene.getStylesheets().addAll(used.getScene().getStylesheets());
            box.getStylesheets().addAll(used.getScene().getRoot().getStylesheets());
        }
        return "Opened panel bean " + Text.quote(name) + " in a new frame " + Text.quote(newFrame(name, scene, box));
    }

    private static String show(Window window, String name) {
        if (window.isShowing()) {
            front(window);
            return "Bean " + Text.quote(name) + " was already open; brought it to front";
        }
        if (!(window instanceof Stage)) {
            return "Bean " + Text.quote(name) + " is a popup, which opens only beside something else; it was not opened";
        }
        ((Stage) window).show(); // does not wait, not even for a modal one
        return "Opened window bean " + Text.quote(name);
    }

    private static void front(Window window) {
        if (window instanceof Stage) {
            ((Stage) window).setIconified(false);
            ((Stage) window).toFront();
        }
    }

    /** Closing the frame sets the bean, the scene or what is in box, free again. Returns the title. */
    private static String newFrame(String name, final Scene scene, final BorderPane box) {
        final Stage stage = new Stage();
        stage.setTitle("swing2mcp: " + name);
        stage.setScene(scene);
        stage.addEventHandler(WindowEvent.WINDOW_HIDDEN, new EventHandler<WindowEvent>() {
            public void handle(WindowEvent event) {
                if (box != null) {
                    box.setCenter(null);
                }
                stage.setScene(null);
            }
        });
        stage.show();
        return stage.getTitle();
    }

    /**
     * The containers of a node, outermost first, with the tabs among them; also those it has no link to, as
     * the content of a tab that was never shown. Empty if no open window contains it.
     */
    private static List<Object> around(Node node) {
        List<Object> path = new ArrayList<Object>();
        for (Window window : FxInternals.windows()) {
            if (window.getScene() != null && find(window.getScene().getRoot(), node, path, 0)) {
                Collections.reverse(path);
                return path;
            }
        }
        return path;
    }

    private static boolean find(Node in, Node node, List<Object> path, int depth) {
        if (in == node) {
            return true;
        }
        if (depth > MAX_DEPTH) {
            return false;
        }
        for (Node child : inside(in)) {
            if (find(child, node, path, depth + 1)) {
                Tab tab = in instanceof TabPane ? tabOf((TabPane) in, child) : null;
                if (tab != null) {
                    path.add(tab);
                }
                path.add(in);
                return true;
            }
        }
        return false;
    }

    static Tab tabOf(TabPane pane, Node content) {
        for (Tab tab : pane.getTabs()) {
            if (tab.getContent() == content) {
                return tab;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- what belongs to what

    /** The nodes directly inside a node as the application built it, those not shown (other tabs) too. */
    static List<Node> inside(Node node) {
        List<Node> nodes = new ArrayList<Node>();
        if (node instanceof TabPane) {
            for (Tab tab : ((TabPane) node).getTabs()) {
                nodes.add(tab.getContent());
            }
        } else if (node instanceof ScrollPane) {
            nodes.add(((ScrollPane) node).getContent());
        } else if (node instanceof SplitPane) {
            nodes.addAll(((SplitPane) node).getItems());
        } else if (node instanceof ToolBar) {
            nodes.addAll(((ToolBar) node).getItems());
        } else if (node instanceof ButtonBar) {
            nodes.addAll(((ButtonBar) node).getButtons());
        } else if (node instanceof Accordion) {
            nodes.addAll(((Accordion) node).getPanes());
        } else if (node instanceof SubScene) {
            nodes.add(((SubScene) node).getRoot());
        } else if (node instanceof Labeled) {
            nodes.add(((Labeled) node).getGraphic());
            nodes.add(node instanceof TitledPane ? ((TitledPane) node).getContent() : null);
        } else if (!FxTree.isLeaf(node) && node instanceof Parent) {
            nodes.addAll(((Parent) node).getChildrenUnmodifiable());
        }
        nodes.removeAll(Collections.singleton(null));
        return nodes;
    }

    /** The windows, the Application, then every node: so none is too far from the start for the search. */
    static List<Object> searchRoots() {
        List<Object> roots = new ArrayList<Object>(FxInternals.windows());
        List<Object> nodes = new ArrayList<Object>();
        for (Object window : roots) {
            Scene scene = ((Window) window).getScene();
            if (scene != null) {
                nodes.add(scene.getRoot());
            }
        }
        for (int i = 0; i < nodes.size() && nodes.size() < MAX_NODES; i++) {
            nodes.addAll(inside((Node) nodes.get(i)));
        }
        roots.addAll(FxInternals.applications());
        roots.addAll(nodes);
        return roots;
    }

    /**
     * What an object leads to: in JavaFX, in a collection, through the fields of the application's classes. The
     * search reads those fields too, but only this adapter can where the application is a module.
     */
    static List<Object> searchChildren(Object object) {
        List<Object> found = new ArrayList<Object>();
        if (object instanceof Collection || object instanceof Map) {
            if (object.getClass().getName().startsWith("java.util.")) { // others may load or compute what they hold
                Collection<?> items = object instanceof Map ? ((Map<?, ?>) object).values() : (Collection<?>) object;
                try {
                    for (Object item : items) {
                        if (found.size() >= MAX_ITEMS) {
                            break;
                        }
                        found.add(item);
                    }
                } catch (RuntimeException e) {
                    // changed by another thread meanwhile: what was seen so far
                }
            }
            return found;
        }
        Object data = null;
        if (object instanceof Window) {
            Window window = (Window) object;
            found.add(window.getScene());
            data = window.getUserData();
            if (window instanceof ContextMenu) {
                found.addAll(((ContextMenu) window).getItems());
            }
        } else if (object instanceof Scene) {
            found.add(((Scene) object).getRoot());
            data = ((Scene) object).getUserData();
        } else if (object instanceof Node) {
            Node node = (Node) object;
            found.addAll(inside(node));
            data = node.getUserData();
            if (node.hasProperties()) {
                addOwn(node.getProperties().values(), found);
            }
            if (node instanceof Control) {
                found.add(((Control) node).getContextMenu());
                addOwn(Collections.singleton(((Control) node).getSkin()), found);
            }
            ObservableList<? extends MenuItem> items = node instanceof MenuBar ? ((MenuBar) node).getMenus()
                    : node instanceof MenuButton ? ((MenuButton) node).getItems() : null;
            if (items != null) {
                found.addAll(items);
            }
            if (node instanceof TabPane) {
                found.addAll(((TabPane) node).getTabs());
            }
        } else if (object instanceof MenuItem) {
            data = ((MenuItem) object).getUserData();
            if (object instanceof Menu) {
                found.addAll(((Menu) object).getItems());
            }
        } else if (object instanceof Tab) {
            found.add(((Tab) object).getContent());
            found.add(((Tab) object).getContextMenu());
            data = ((Tab) object).getUserData();
        } else if (object instanceof Dialog) {
            found.add(((Dialog<?>) object).getDialogPane());
        }
        if (data != null) {
            found.add(data);
        }
        if (object instanceof EventTarget) {
            found.addAll(FxInternals.handlers(object));
        }
        for (Field field : ownFields(object)) {
            try {
                found.add(field.get(object));
            } catch (IllegalAccessException ignored) {
                // inaccessible field
            }
        }
        return found;
    }

    private static void addOwn(Collection<?> objects, List<Object> to) {
        for (Object object : objects) {
            if (object != null && !FxNaming.isPlatformClass(object.getClass())) {
                to.add(object);
            }
        }
    }

    /** The readable fields for objects that the application's classes declare. */
    static List<Field> ownFields(Object object) {
        if (FxNaming.isPlatformClass(object.getClass())) {
            return Collections.emptyList();
        }
        List<Field> fields = new ArrayList<Field>();
        for (Class<?> k = object.getClass(); k != null && !FxNaming.isPlatformClass(k); k = k.getSuperclass()) {
            try {
                FxNaming.open(k);
                for (Field field : k.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                        continue;
                    }
                    try {
                        field.setAccessible(true);
                        fields.add(field);
                    } catch (RuntimeException ignored) {
                        // InaccessibleObjectException: a module that could not be opened
                    }
                }
            } catch (LinkageError ignored) {
                // a field type that is not there
            }
        }
        return fields;
    }
}
