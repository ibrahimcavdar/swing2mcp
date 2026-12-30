package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.fx.FxMembers.Member;

import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Cell;
import javafx.scene.control.Dialog;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.stage.Window;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Everything that is no public API of every JavaFX from 8 on: internal members and public ones that came
 * later. No other class of this package may reach for such things ({@link FxDragsInternals} is the part of this
 * one for dragging), and none may use API that is newer than JavaFX 8: the compiler does not notice, because it
 * sees JavaFX 17.
 *
 * <p>Each member is looked up once, when this class is loaded, under the names it has in the different
 * versions. One that a runtime lacks makes only the feature that needs it fail, with a message that names it
 * ({@link #missing()} lists them). Methods named {@code has...} tell in advance. All but
 * {@link #state()} are for the JavaFX thread.
 */
final class FxInternals {

    /** What the toolkit is doing, as far as {@link #state()} can tell. */
    enum State { NOT_STARTED, STARTING, RUNNING, ENDED, UNKNOWN }

    private static final FxMembers MEMBERS = new FxMembers();

    private static final Class<?> SCENE_LISTENER = FxMembers.type("com.sun.javafx.tk.TKSceneListener");
    private static final Class<?> GLASS_SCENE = FxMembers.type("com.sun.javafx.tk.quantum.GlassScene");
    private static final Class<?> KEY_HANDLER = FxMembers.type("javafx.scene.Scene$KeyHandler");
    private static final Class<?> EMBEDDED = FxMembers.type("com.sun.javafx.stage.EmbeddedWindow");
    private static final Class<?> PLATFORM = FxMembers.type("com.sun.javafx.application.PlatformImpl");

    private static final Member WINDOWS = MEMBERS.method("the list of windows", 0,
            Window.class, "getWindows", Window.class, "impl_getWindows");
    private static final Member SCENE_PEER = MEMBERS.field("sending input to a scene",
            Scene.class, "peer", Scene.class, "impl_peer");
    private static final Member LISTENER = MEMBERS.field("sending input to a scene", GLASS_SCENE, "sceneListener");
    /** 17 parameters where the back and forward buttons are known, 15 before. */
    private static final boolean MOUSE_17 = FxMembers.has(SCENE_LISTENER, "mouseEvent", 17);
    private static final Member MOUSE = MEMBERS.method("mouse input", MOUSE_17 ? 17 : 15, SCENE_LISTENER, "mouseEvent");
    private static final Member SCROLL = MEMBERS.method("the mouse wheel", 22, SCENE_LISTENER, "scrollEvent");
    private static final Member MENU = MEMBERS.method("context menus", 5, SCENE_LISTENER, "menuEvent");
    private static final Member KEY = MEMBERS.method("key input", 1, SCENE_LISTENER, "keyEvent");
    private static final Member PICK = MEMBERS.method("finding what is at a point", 2, Scene.class, "pick");
    private static final Member SCENE_FOCUSED = MEMBERS.field("the focus of a scene",
            Scene.class, "windowFocused", KEY_HANDLER, "windowFocused");
    private static final Member SET_SCENE_FOCUSED = MEMBERS.method("the focus of a scene", 1,
            Scene.class, "setWindowFocused", KEY_HANDLER, "setWindowFocused");
    private static final Member KEY_HANDLER_OF = SCENE_FOCUSED.of(KEY_HANDLER)
            ? MEMBERS.method("the focus of a scene", 0, Scene.class, "getKeyHandler") : null;

    private static final Member CELL_UPDATE = MEMBERS.method("the text of a cell that is being edited", 2,
            Cell.class, "updateItem");
    private static final Member ITEM_NODE = MEMBERS.method("clicking menu items", 0,
            MenuItem.class, "getStyleableNode", MenuItem.class, "impl_styleableGetNode");
    private static final Member COLUMN_OF = MEMBERS.method("clicking column headers", 0,
            FxMembers.type("javafx.scene.control.skin.TableColumnHeader"), "getTableColumn",
            FxMembers.type("com.sun.javafx.scene.control.skin.TableColumnHeader"), "getTableColumn");
    /** Came with the change that makes a spinner take its text over when it loses the focus. */
    private static final boolean SPINNER_COMMITS = FxMembers.has(Spinner.class, "commitValue", 0);
    private static final Member INITIALIZED = MEMBERS.field("the state of JavaFX", PLATFORM, "initialized");
    private static final Member EXITED = MEMBERS.field("the state of JavaFX", PLATFORM, "toolkitExit");
    private static final Member STARTUP = MEMBERS.field("the state of JavaFX", PLATFORM, "startupLatch");
    private static final Member APPLICATIONS = MEMBERS.field("the Application object",
            FxMembers.type("com.sun.javafx.application.ParametersImpl"), "params");

    private FxInternals() {
    }

    /** What this JavaFX lacks: "mouse input: no TKSceneListener.mouseEvent", one entry per member. */
    static List<String> missing() {
        return MEMBERS.missing();
    }

    // ---------------------------------------------------------------- the toolkit

    /** Any thread; never blocks and starts nothing. */
    static State state() {
        if (!INITIALIZED.found() || !EXITED.found() || !STARTUP.found()) {
            return State.UNKNOWN;
        }
        if (!((AtomicBoolean) INITIALIZED.get(null)).get()) {
            return State.NOT_STARTED;
        }
        if (((AtomicBoolean) EXITED.get(null)).get()) {
            return State.ENDED;
        }
        return ((CountDownLatch) STARTUP.get(null)).getCount() > 0 ? State.STARTING : State.RUNNING;
    }

    /** All windows that are showing, popups and embedded ones too, in the order they were shown. */
    static List<Window> windows() {
        Object found = WINDOWS.call(null);
        List<Window> windows = new ArrayList<Window>();
        Iterator<?> i = found instanceof Iterator ? (Iterator<?>) found : ((Iterable<?>) found).iterator();
        while (i.hasNext()) {
            Object window = i.next();
            if (window != null) {
                windows.add((Window) window);
            }
        }
        if (found instanceof Iterator) {
            Collections.reverse(windows); // JavaFX 8 begins with the newest
        }
        return windows;
    }

    /** Whether a window is no window of its own but the inside of a JFXPanel in a Swing window. */
    static boolean isEmbedded(Window window) {
        return EMBEDDED != null && EMBEDDED.isInstance(window);
    }

    // ---------------------------------------------------------------- input

    /** Whether a scene can get input: not after its window was closed, e.g. by the press before a release. */
    static boolean hasPeer(Scene scene) {
        return scene != null && SCENE_PEER.get(scene) != null;
    }

    /** Throws, naming what is missing, if this JavaFX does not let us send mouse events. */
    static void needInput() {
        SCENE_PEER.needed();
        LISTENER.needed();
        MOUSE.needed();
        PICK.needed();
    }

    private static Object listener(Scene scene) {
        Object peer = SCENE_PEER.get(scene);
        if (peer == null) {
            throw new IllegalArgumentException("the window is closed");
        }
        return LISTENER.get(peer);
    }

    /**
     * What the window system reports for the mouse. x and y are the scene's, button is the one that changed
     * (NONE for a move); the last three say which buttons are down after the event.
     */
    static void mouse(Scene scene, EventType<MouseEvent> type, double x, double y, double screenX, double screenY,
                      MouseButton button, boolean shift, boolean ctrl, boolean alt, boolean meta,
                      boolean primary, boolean middle, boolean secondary) {
        Object[] args = {type, x, y, screenX, screenY, button, false, false, shift, ctrl, alt, meta,
                primary, middle, secondary, false, false};
        MOUSE.call(listener(scene), MOUSE_17 ? args : java.util.Arrays.copyOf(args, 15));
    }

    /** One turn of the wheel; positive deltas scroll towards the start, 40 per notch. */
    static void scroll(Scene scene, double notchesX, double notchesY, double x, double y, double screenX,
                       double screenY, boolean shift, boolean ctrl, boolean alt, boolean meta) {
        SCROLL.call(listener(scene), ScrollEvent.SCROLL, notchesX, notchesY, notchesX, notchesY, 40.0, 40.0,
                0, 0, 0, 0, 0, x, y, screenX, screenY, shift, ctrl, alt, meta, false, false);
    }

    /** The request for a context menu, which follows a click with the right button or the menu key. */
    static void menu(Scene scene, double x, double y, double screenX, double screenY, boolean keyboard) {
        MENU.call(listener(scene), x, y, screenX, screenY, keyboard);
    }

    static void key(Scene scene, KeyEvent event) {
        KEY.call(listener(scene), event);
    }

    /** What the mouse would hit at a point of the scene, or null. Popups are scenes of their own. */
    static Node pick(Scene scene, double x, double y) {
        PickResult result = (PickResult) PICK.call(scene, x, y);
        return result == null ? null : result.getIntersectedNode();
    }

    /** Whether a scene acts as one with the keyboard focus. */
    static boolean isFocused(Scene scene) {
        Object holder = SCENE_FOCUSED.of(KEY_HANDLER) ? KEY_HANDLER_OF.call(scene) : scene;
        return (Boolean) SCENE_FOCUSED.get(holder);
    }

    /**
     * Gives a scene the keyboard focus, or takes it, without the window system knowing. The focus of the
     * window itself must stay as it is: a popup that opens later would fail to grab it.
     */
    static void setFocused(Scene scene, boolean focused) {
        Object holder = SET_SCENE_FOCUSED.of(KEY_HANDLER) ? KEY_HANDLER_OF.call(scene) : scene;
        SET_SCENE_FOCUSED.call(holder, focused);
    }

    // ---------------------------------------------------------------- controls

    /** {@code cell.updateItem(item, false)}: has a cell show an item without giving it a place. */
    static void updateItem(Cell<?> cell, Object item) {
        CELL_UPDATE.call(cell, item, false);
    }

    /** {@code cell.updateItem(null, true)}. */
    static void empty(Cell<?> cell) {
        CELL_UPDATE.call(cell, null, true);
    }

    /** The node that shows a menu item while its menu is open, or null. */
    static Node nodeOf(MenuItem item) {
        return (Node) ITEM_NODE.call(item);
    }

    /** The column whose header a node is, or null. */
    static Object columnOf(Node header) {
        return COLUMN_OF.isMemberOf(header) ? COLUMN_OF.call(header) : null;
    }

    /** Whether a spinner takes the typed text over when it loses the focus: not in JavaFX 8. */
    static boolean spinnerCommitsOnFocusLoss() {
        return SPINNER_COMMITS;
    }

    /** Has a list, table or tree make new cells; false if this JavaFX cannot (it came with 8u60). */
    static boolean refresh(Node control) {
        try {
            control.getClass().getMethod("refresh").invoke(control);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- the application's objects

    private static final String EVENTS = "com.sun.javafx.event.";
    private static final String FXML = "javafx.fxml.FXMLLoader$";
    private static final int MAX_HANDLERS = 200;

    /** What JavaFX keeps for the Application object that it made: the only way to it. */
    static Collection<?> applications() {
        try {
            return new ArrayList<Object>(((Map<?, ?>) APPLICATIONS.get(null)).keySet());
        } catch (RuntimeException e) {
            return Collections.emptyList(); // the search goes on with the windows
        }
    }

    /**
     * The application's event handlers of a window, node, menu item or tab, and for an FXML handler
     * (onAction="#save") the controller. Public API tells a handler only to whom set it, so the objects that
     * JavaFX keeps them in are read, whatever their fields are called in this version.
     */
    static List<Object> handlers(Object target) {
        List<Object> found = new ArrayList<Object>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        follow(target instanceof Window ? ((Window) target).getEventDispatcher()
                : target instanceof Scene ? ((Scene) target).getEventDispatcher()
                : target instanceof Node ? ((Node) target).getEventDispatcher() : null, seen, found);
        if (target instanceof MenuItem || target instanceof Tab || target instanceof Dialog) {
            for (Class<?> k = target.getClass(); k != null; k = k.getSuperclass()) {
                for (Field field : k.getDeclaredFields()) {
                    if (field.getType().getName().startsWith(EVENTS) && !Modifier.isStatic(field.getModifiers())) {
                        follow(valueOf(field, target), seen, found);
                    }
                }
            }
        }
        return found;
    }

    private static void follow(Object object, Set<Object> seen, List<Object> to) {
        if (object == null || seen.size() > MAX_HANDLERS || !seen.add(object)) {
            return;
        }
        String name = object.getClass().getName();
        if (object instanceof Map) {
            for (Object value : ((Map<?, ?>) object).values()) {
                follow(value, seen, to);
            }
        } else if (name.startsWith(EVENTS) || name.startsWith(FXML)
                || name.startsWith("com.sun.javafx.") && name.endsWith("EventDispatcher")) {
            for (Class<?> k = object.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                for (Field field : k.getDeclaredFields()) {
                    if (!field.getType().isPrimitive() && !Modifier.isStatic(field.getModifiers())) {
                        follow(valueOf(field, object), seen, to);
                    }
                }
            }
        } else if (!FxNaming.isPlatformClass(object.getClass())) {
            to.add(object);
        }
    }

    private static Object valueOf(Field field, Object target) {
        try {
            field.setAccessible(true);
            return field.get(target);
        } catch (Exception e) {
            return null; // closed (InaccessibleObjectException); the search is best effort
        }
    }

    // ---------------------------------------------------------------- the real mouse and keyboard

    private static final Class<?> ROBOT = FxMembers.type("javafx.scene.robot.Robot"); // from 11 on
    private static final Class<?> GLASS_ROBOT = FxMembers.type("com.sun.glass.ui.Robot"); // 8
    private static final Class<?> GLASS_APP = FxMembers.type("com.sun.glass.ui.Application");

    /** Moves the pointer and presses keys through the operating system, in JavaFX's own coordinates. */
    static final class OsInput {

        private final Object robot;
        private final Class<?> type;

        OsInput() {
            if (ROBOT != null) {
                type = ROBOT;
                try {
                    robot = ROBOT.getConstructor().newInstance();
                } catch (Exception e) {
                    throw new IllegalArgumentException("Not possible with this version of JavaFX: mode=os needs "
                            + "Robot (" + e + ")");
                }
            } else {
                type = GLASS_ROBOT;
                Object app = MEMBERS.method("mode=os", 0, GLASS_APP, "GetApplication").call(null);
                robot = MEMBERS.method("mode=os", 0, GLASS_APP, "createRobot").call(app);
            }
        }

        void key(KeyCode code, boolean press) {
            Object key = type == ROBOT ? code : MEMBERS.method("mode=os", 0, KeyCode.class, "impl_getCode").call(code);
            MEMBERS.method("mode=os", 1, type, press ? "keyPress" : "keyRelease").call(robot, key);
        }

        void move(double x, double y) {
            if (type == ROBOT) {
                MEMBERS.method("mode=os", 2, type, "mouseMove").call(robot, x, y);
            } else {
                MEMBERS.method("mode=os", 2, type, "mouseMove").call(robot, (int) Math.round(x), (int) Math.round(y));
            }
        }

        Point2D pointer() {
            return new Point2D(((Number) MEMBERS.method("mode=os", 0, type, "getMouseX").call(robot)).doubleValue(),
                    ((Number) MEMBERS.method("mode=os", 0, type, "getMouseY").call(robot)).doubleValue());
        }

        void button(MouseButton button, boolean press) {
            Object which = type == ROBOT ? new MouseButton[]{button}
                    : (Object) (button == MouseButton.PRIMARY ? 1 : button == MouseButton.SECONDARY ? 2 : 4);
            MEMBERS.method("mode=os", 1, type, press ? "mousePress" : "mouseRelease").call(robot, which);
        }

        void close() {
            if (type != ROBOT) {
                MEMBERS.method("mode=os", 0, type, "destroy").call(robot);
            }
        }
    }

    // ---------------------------------------------------------------- Swing content

    private static volatile Member swingContent;

    /** Whether a node shows Swing content. The module javafx.swing is often absent, so it goes by name. */
    static boolean isSwingNode(Node node) {
        for (Class<?> c = node.getClass(); c != null && c != Node.class; c = c.getSuperclass()) {
            if (c.getName().equals("javafx.embed.swing.SwingNode")) {
                if (swingContent == null) {
                    swingContent = MEMBERS.method("Swing content", 0, c, "getContent");
                }
                return true;
            }
        }
        return false;
    }

    /** The Swing component inside a {@link #isSwingNode SwingNode}, or null. */
    static Object swingContent(Node node) {
        return isSwingNode(node) ? swingContent.call(node) : null;
    }

    private static volatile Member engine;
    private static volatile Member script;
    /** Reads only; a page so large that this would hold up the application counts as one that cannot be read. */
    private static final String PAGE_TEXT = "(function() { var b = document.body; "
            + "return !b || b.textContent.length > 200000 ? '' : b.innerText; })()";

    /** The text of the page in a WebView, or "" if there is none. The module javafx.web is often absent. */
    static String webText(Node webView) {
        try {
            if (script == null) {
                Class<?> type = webView.getClass();
                while (!type.getName().equals("javafx.scene.web.WebView")) {
                    type = type.getSuperclass();
                }
                engine = MEMBERS.method("the text of a web page", 0, type, "getEngine");
                script = MEMBERS.method("the text of a web page", 1, engine.call(webView).getClass(), "executeScript");
            }
            Object text = script.call(engine.call(webView), PAGE_TEXT);
            return text instanceof String ? ((String) text).trim() : "";
        } catch (RuntimeException e) {
            return ""; // no page yet, or one that allows no scripts
        }
    }
}
