package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.RefRegistry;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;

import javafx.application.Application;
import javafx.collections.ObservableList;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SubScene;
import javafx.scene.control.Accordion;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.DialogPane;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToolBar;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Pane;
import javafx.stage.Window;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Rebuilds screens after their construction code was reloaded, by the same rule as for Swing: in place by
 * calling the class's own init method again (the object stays, and with it everything that points to it), else
 * by a new instance in the place of the old one.
 *
 * <p>Two things differ. {@code initialize()} and {@code init()} are JavaFX's to call, once, and are never called
 * here. And most JavaFX screens are no class of their own: what an FXML file or a plain class has built cannot
 * be built again from here, which the answer says.
 */
final class FxRebuilder {

    /** The names of the Swing side without {@code initialize} and {@code init}. */
    private static final String[] INIT_NAMES = {"initComponents", "jbInit", "$$$setupUI$$$", "initUI", "initGUI",
            "initGui", "initUi", "createUI", "buildUI", "createComponents", "setupUI"};
    private static final int MAX_OBJECTS = 20000;
    private static final int MAX_DEPTH = 500;

    /** Instances replaced earlier; only used on the JavaFX thread. */
    private static final Set<Object> RETIRED = Collections.newSetFromMap(new WeakHashMap<Object, Boolean>());

    private final RefRegistry refs;
    private final Set<Class<?>> types;
    private final Set<Object> explicit = identitySet();
    private final Set<Object> done = identitySet();
    private final Set<Object> fromFxml = identitySet();
    private final List<String> lines = new ArrayList<String>();
    private volatile boolean ran;

    private FxRebuilder(RefRegistry refs, Set<Class<?>> types, List<Object> explicit) {
        this.refs = refs;
        this.types = types;
        this.explicit.addAll(explicit);
    }

    private static Set<Object> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
    }

    // ---------------------------------------------------------------- what builds a screen

    /** To find out whether code that builds a screen changed; not all of these are called again. */
    static Method initMethod(Class<?> type) {
        Method again = Node.class.isAssignableFrom(type) || Window.class.isAssignableFrom(type) ? initAgain(type) : null;
        if (again != null) {
            return again;
        }
        for (Class<?> k = type; k != null && !FxNaming.isPlatformClass(k); k = k.getSuperclass()) {
            for (Method method : k.getDeclaredMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                boolean found = Application.class.isAssignableFrom(type)
                        ? method.getName().equals("start") && parameters.length == 1
                        && Window.class.isAssignableFrom(parameters[0])
                        : isController(type) && method.getName().equals("initialize")
                        && (parameters.length == 0 || parameters.length == 2);
                if (found && !method.isBridge() && !Modifier.isStatic(method.getModifiers())) {
                    return method;
                }
            }
        }
        return null;
    }

    /** The method that may be called again to build the UI, searched through application superclasses, or null. */
    private static Method initAgain(Class<?> type) {
        for (Class<?> k = type; k != null && !FxNaming.isPlatformClass(k); k = k.getSuperclass()) {
            for (Method method : k.getDeclaredMethods()) {
                if (isInit(method) && isAnnotated(method, "PostConstruct")) {
                    return method;
                }
            }
        }
        for (String name : INIT_NAMES) {
            for (Class<?> k = type; k != null && !FxNaming.isPlatformClass(k); k = k.getSuperclass()) {
                for (Method method : k.getDeclaredMethods()) {
                    if (method.getName().equals(name) && isInit(method)) {
                        return method;
                    }
                }
            }
        }
        return null;
    }

    /** One that returns something (Parent createUI()) leaves it to its caller to put it on the screen. */
    private static boolean isInit(Method method) {
        return method.getParameterTypes().length == 0 && method.getReturnType() == void.class
                && !Modifier.isStatic(method.getModifiers());
    }

    private static boolean isController(Class<?> type) {
        for (Class<?> k = type; k != null && !FxNaming.isPlatformClass(k); k = k.getSuperclass()) {
            for (Class<?> i : k.getInterfaces()) {
                if (i.getName().equals("javafx.fxml.Initializable")) {
                    return true;
                }
            }
            for (Field field : k.getDeclaredFields()) {
                if (isAnnotated(field, "FXML")) {
                    return true;
                }
            }
            for (Method method : k.getDeclaredMethods()) {
                if (isAnnotated(method, "FXML")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isAnnotated(AnnotatedElement element, String... simpleNames) {
        for (Annotation annotation : element.getDeclaredAnnotations()) {
            for (String name : simpleNames) {
                if (annotation.annotationType().getSimpleName().equals(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- after a hot reload

    static Result rebuild(RefRegistry refs, String description, Set<Class<?>> types, List<Object> explicit,
                          List<String> rebuilt) {
        final FxRebuilder rebuilder = new FxRebuilder(refs, types, explicit);
        Result result = FxSteps.perform(description, new Runnable() {
            public void run() {
                rebuilder.run();
            }
        });
        synchronized (rebuilder.lines) {
            rebuilt.addAll(rebuilder.lines);
        }
        if (!rebuilder.ran && !(types.isEmpty() && explicit.isEmpty())) {
            rebuilt.add("JavaFX screens: not rebuilt: the UI thread did not answer. Reopen them or restart.");
        }
        return result;
    }

    private void line(String line) {
        synchronized (lines) {
            lines.add(line);
        }
    }

    private void line(Object target, String outcome) {
        line(simpleName(target.getClass()) + " [ref=" + refs.refFor(target) + "]" + ": " + outcome);
    }

    private static String simpleName(Class<?> type) {
        return type.getName().substring(type.getName().lastIndexOf('.') + 1);
    }

    private void run() {
        ran = true;
        List<Object> away = new ArrayList<Object>();
        if (!types.isEmpty() || !explicit.isEmpty()) {
            for (Object object : reachable(null)) {
                collectFxml(object);
                if (object instanceof Window || object instanceof Node) {
                    away.add(object); // those in an open window are done before
                }
            }
        }
        for (Window window : FxInternals.windows()) {
            visit(window);
        }
        // Screens that the application keeps for later: closed windows, views not in a window now.
        for (Object object : away) {
            if (object instanceof Window) {
                visit((Window) object);
            } else if (RETIRED.contains(object)) {
                continue; // something still points to it, but the application's screen has the new one
            } else if (((Node) object).getScene() != null) {
                visit(((Node) object).getScene().getRoot(), ((Node) object).getScene(), 0);
            } else {
                Node top = (Node) object;
                for (int i = 0; i < MAX_DEPTH && top.getParent() != null; i++) {
                    top = top.getParent();
                }
                visit(top, null, 0);
            }
        }
        for (Object object : explicit) {
            if (!done.contains(object)) {
                if (object instanceof Node) {
                    rebuild((Node) object, null);
                } else {
                    line(object, "not rebuilt: only windows and what is in them can be");
                }
            }
        }
        for (Class<?> type : types) {
            if (Application.class.isAssignableFrom(type)) {
                line(simpleName(type) + ": not rebuilt: JavaFX calls start() only once. Restart the application.");
            } else if (isController(type) && !Node.class.isAssignableFrom(type) && !Window.class.isAssignableFrom(type)) {
                line(simpleName(type) + ": not rebuilt: it is the controller of an FXML screen, set up only when the "
                        + "FXML is loaded. Reopen the screen or restart.");
            } else if (!Node.class.isAssignableFrom(type) && !Window.class.isAssignableFrom(type)) {
                line(simpleName(type) + ": not rebuilt: it builds screens but is not one itself, so what it has "
                        + "built is still the old. Reopen the screen or restart.");
            }
        }
    }

    private boolean isTarget(Object element) {
        if (explicit.contains(element)) {
            return true;
        }
        for (Class<?> k = element.getClass(); k != null && !FxNaming.isPlatformClass(k); k = k.getSuperclass()) {
            if (types.contains(k)) {
                return true;
            }
        }
        return false;
    }

    private void visit(Window window) {
        if (!done.add(window) || window.getScene() == null) {
            return;
        }
        if (isTarget(window)) {
            Method init = initAgain(window.getClass());
            String outcome = init != null ? inPlace(window, init)
                    : "not rebuilt: no init method found (its UI is built in the constructor). Close and reopen it, "
                    + "or restart the application.";
            line(window, outcome);
            if (outcome.startsWith(REBUILT)) {
                return;
            }
        }
        visit(window.getScene().getRoot(), window.getScene(), 0);
    }

    /** Outer nodes first; what is inside a rebuilt one is new already. */
    private void visit(Node node, Object holder, int depth) {
        if (!done.add(node) || depth > MAX_DEPTH) {
            return;
        }
        if (isTarget(node)) {
            String outcome = rebuild(node, holder);
            if (outcome.startsWith(REBUILT) || outcome.startsWith(REPLACED)) {
                return;
            }
        }
        if (FxItems.isVirtual(node)) {
            renewCells(node);
            return;
        }
        if (node instanceof Parent && !FxNaming.isPlatformClass(node.getClass())) {
            ((Parent) node).requestLayout(); // layoutChildren() may have changed
        }
        for (Node child : FxBeans.inside(node)) {
            visit(child, node, depth + 1);
        }
    }

    private static final String REBUILT = "rebuilt in place";
    private static final String REPLACED = "replaced by a new instance";

    /** Adds the line, for the node that is there afterwards, and returns what was done. */
    private String rebuild(Node node, Object holder) {
        done.add(node);
        String outcome;
        Node now = node;
        Method init = FxNaming.isPlatformClass(node.getClass()) ? null : initAgain(node.getClass());
        if (init != null && canEmpty(node)) {
            outcome = inPlace(node, init);
        } else {
            Node[] fresh = new Node[1];
            outcome = replace(node, holder, fresh);
            now = fresh[0] == null ? node : fresh[0];
        }
        line(now, outcome);
        return outcome;
    }

    // ---------------------------------------------------------------- in place

    private static String inPlace(Object target, Method init) {
        FxNaming.open(init.getDeclaringClass());
        try {
            init.setAccessible(true);
            if (target instanceof Node) {
                empty((Node) target);
            }
            init.invoke(target);
        } catch (InvocationTargetException e) {
            return "rebuild failed: " + init.getName() + "() threw " + e.getCause();
        } catch (Exception e) {
            return "rebuild failed: cannot call " + init.getName() + "(): " + e;
        }
        return REBUILT + " by calling " + init.getName() + "() again";
    }

    private static boolean canEmpty(Node node) {
        return contents(node) != null || node instanceof ScrollPane || node instanceof TitledPane;
    }

    private static void empty(Node node) {
        if (node instanceof ScrollPane) {
            ((ScrollPane) node).setContent(null);
        } else if (node instanceof TitledPane) {
            ((TitledPane) node).setContent(null);
        } else {
            if (node instanceof BorderPane) {
                BorderPane pane = (BorderPane) node;
                pane.setTop(null);
                pane.setLeft(null);
                pane.setCenter(null);
                pane.setRight(null);
                pane.setBottom(null);
            } else if (node instanceof GridPane) {
                ((GridPane) node).getColumnConstraints().clear();
                ((GridPane) node).getRowConstraints().clear();
            }
            contents(node).clear();
        }
    }

    /** The list a container keeps its parts in, or null if it has none that others may change. */
    private static ObservableList<?> contents(Node node) {
        return node instanceof DialogPane ? null
                : node instanceof Pane ? ((Pane) node).getChildren()
                : node instanceof Group ? ((Group) node).getChildren()
                : node instanceof TabPane ? ((TabPane) node).getTabs()
                : node instanceof SplitPane ? ((SplitPane) node).getItems()
                : node instanceof ToolBar ? ((ToolBar) node).getItems()
                : node instanceof ButtonBar ? ((ButtonBar) node).getButtons()
                : node instanceof Accordion ? ((Accordion) node).getPanes()
                : node instanceof TableView ? ((TableView<?>) node).getColumns()
                : node instanceof TreeTableView ? ((TreeTableView<?>) node).getColumns() : null;
    }

    // ---------------------------------------------------------------- a new instance

    private String replace(Node old, Object holder, Node[] result) {
        if (FxNaming.isPlatformClass(old.getClass())) {
            return "not rebuilt: it is JavaFX's own. Give the ref of a screen that is a class of the application";
        }
        if (holder == null) {
            return "not rebuilt: it is not part of a window";
        }
        if (fromFxml.contains(old)) {
            return "not rebuilt: it is part of an FXML screen, which sets it up. Reopen the screen or restart.";
        }
        Constructor<?> constructor;
        try {
            constructor = old.getClass().getDeclaredConstructor();
        } catch (NoSuchMethodException e) {
            return "not rebuilt: no init method and no no-argument constructor. Reopen the screen or restart.";
        }
        if (hasInjectedFields(old.getClass())) {
            return "not rebuilt: its fields are injected, which a new instance would lack. Reopen the screen or restart.";
        }
        if (old.visibleProperty().isBound() || old.managedProperty().isBound() || old.disableProperty().isBound()) {
            return "not rebuilt: its state is bound to something a new instance would not follow. "
                    + "Reopen the screen or restart.";
        }
        Place place = placeOf(old, holder);
        if (place == null) {
            return "not rebuilt: what contains it does not let others replace it. Reopen the screen or restart.";
        }
        FxNaming.open(old.getClass());
        Node fresh;
        try {
            constructor.setAccessible(true);
            fresh = (Node) constructor.newInstance();
        } catch (InvocationTargetException e) {
            return "rebuild failed: the constructor threw " + e.getCause();
        } catch (Exception e) {
            return "rebuild failed: " + e;
        }
        takeOver(old, fresh);
        try {
            place.put(fresh);
        } catch (RuntimeException e) {
            return "rebuild failed: " + e; // e.g. the place is bound
        }
        result[0] = fresh;
        done.add(fresh);
        RETIRED.add(old);
        String empty = emptyFields(old, fresh);
        int[] updated = updateReferences(old, fresh);
        return REPLACED + " (no init method)"
                + (updated[0] > 0 ? "; updated " + updated[0] + " field reference(s) to it" : "")
                + (updated[1] > 0 ? "; " + updated[1] + " in event handlers could not be changed" : "")
                + (empty.length() > 0 ? "; empty now, set after its construction: " + empty : "");
    }

    /** What the old instance was given later (a callback, the data it shows) and the new one does not have. */
    private static String emptyFields(Node old, Node fresh) {
        List<String> names = new ArrayList<String>();
        for (Field field : FxBeans.ownFields(old)) {
            try {
                if (!field.isSynthetic() && field.get(old) != null && field.get(fresh) == null) {
                    names.add(field.getName());
                }
            } catch (IllegalAccessException ignored) {
                // inaccessible field
            }
        }
        return names.toString().replace("[", "").replace("]", "");
    }

    private static boolean hasInjectedFields(Class<?> type) {
        for (Class<?> k = type; k != null && !FxNaming.isPlatformClass(k); k = k.getSuperclass()) {
            for (Field field : k.getDeclaredFields()) {
                if (isAnnotated(field, "Autowired", "Inject", "Resource", "Value")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** What the container has set on the old node: its place in the layout, whether it shows, its id. */
    private static void takeOver(Node old, Node fresh) {
        if (old.hasProperties()) {
            for (Map.Entry<Object, Object> entry : old.getProperties().entrySet()) {
                // the keys of layout constraints: gridpane-row, hbox-hgrow, pane-top-anchor
                if (entry.getKey() instanceof String && ((String) entry.getKey()).indexOf('-') > 0
                        && !fresh.getProperties().containsKey(entry.getKey())) {
                    fresh.getProperties().put(entry.getKey(), entry.getValue());
                }
            }
        }
        if (fresh.getId() == null && !fresh.idProperty().isBound()) {
            fresh.setId(old.getId());
        }
        if (!fresh.visibleProperty().isBound()) {
            fresh.setVisible(old.isVisible());
        }
        if (!fresh.managedProperty().isBound()) {
            fresh.setManaged(old.isManaged());
        }
        if (!fresh.disableProperty().isBound()) {
            fresh.setDisable(old.isDisable());
        }
    }

    /** Where a node is, to put another one there. */
    private interface Place {
        void put(Node fresh);
    }

    private static Place placeOf(final Node old, final Object holder) {
        if (holder instanceof Scene) {
            return new Place() {
                public void put(Node fresh) {
                    ((Scene) holder).setRoot((Parent) fresh);
                }
            };
        }
        if (holder instanceof SubScene) {
            return new Place() {
                public void put(Node fresh) {
                    ((SubScene) holder).setRoot((Parent) fresh);
                }
            };
        }
        if (holder instanceof ScrollPane) {
            return new Place() {
                public void put(Node fresh) {
                    ((ScrollPane) holder).setContent(fresh);
                }
            };
        }
        if (holder instanceof TabPane) {
            final Tab tab = FxBeans.tabOf((TabPane) holder, old);
            return tab == null ? null : new Place() {
                public void put(Node fresh) {
                    tab.setContent(fresh);
                }
            };
        }
        if (holder instanceof Labeled) {
            return new Place() {
                public void put(Node fresh) {
                    if (((Labeled) holder).getGraphic() == old) {
                        ((Labeled) holder).setGraphic(fresh);
                    } else {
                        ((TitledPane) holder).setContent(fresh);
                    }
                }
            };
        }
        if (holder instanceof BorderPane) {
            final BorderPane pane = (BorderPane) holder;
            return new Place() {
                public void put(Node fresh) {
                    if (pane.getTop() == old) {
                        pane.setTop(fresh);
                    } else if (pane.getLeft() == old) {
                        pane.setLeft(fresh);
                    } else if (pane.getCenter() == old) {
                        pane.setCenter(fresh);
                    } else if (pane.getRight() == old) {
                        pane.setRight(fresh);
                    } else if (pane.getBottom() == old) {
                        pane.setBottom(fresh);
                    } else {
                        pane.getChildren().set(pane.getChildren().indexOf(old), fresh);
                    }
                }
            };
        }
        if (holder instanceof DialogPane) {
            final DialogPane pane = (DialogPane) holder;
            return pane.getContent() != old ? null : new Place() {
                public void put(Node fresh) {
                    pane.setContent(fresh);
                }
            };
        }
        final ObservableList<?> parts = holder instanceof Node ? contents((Node) holder) : null;
        return parts == null || parts.indexOf(old) < 0 ? null : new Place() {
            @SuppressWarnings("unchecked")
            public void put(Node fresh) {
                ((ObservableList<Node>) parts).set(parts.indexOf(old), fresh);
            }
        };
    }

    // ---------------------------------------------------------------- references

    /**
     * Points the fields of the application's objects from the old instance to the new one. Returns how many
     * were changed and how many could not be: what a lambda has captured is final.
     */
    private static int[] updateReferences(Node old, Node fresh) {
        int[] count = new int[2];
        for (Object owner : reachable(old)) {
            for (Field field : FxBeans.ownFields(owner)) {
                if (!field.getType().isInstance(fresh)) {
                    continue;
                }
                try {
                    if (field.get(owner) == old) {
                        try {
                            field.set(owner, fresh);
                            count[0]++;
                        } catch (IllegalAccessException e) {
                            count[1]++;
                        }
                    }
                } catch (IllegalAccessException ignored) {
                    // inaccessible field
                }
            }
        }
        return count;
    }

    /**
     * The objects of the application and of JavaFX that lead from the open windows and the Application to
     * others, found as the search for Spring does; except goes no further.
     */
    private static List<Object> reachable(Object except) {
        List<Object> found = new ArrayList<Object>();
        Set<Object> seen = identitySet();
        Deque<Object> queue = new ArrayDeque<Object>(FxBeans.searchRoots());
        while (!queue.isEmpty() && found.size() < MAX_OBJECTS) {
            Object object = queue.poll();
            if (object == except || !seen.add(object)) {
                continue;
            }
            found.add(object);
            for (Object child : FxBeans.searchChildren(object)) {
                if (child != null) {
                    queue.add(child);
                }
            }
        }
        return found;
    }

    /** Notes which nodes a controller got from its FXML file. */
    private void collectFxml(Object object) {
        for (Field field : FxBeans.ownFields(object)) {
            try {
                if (Node.class.isAssignableFrom(field.getType()) && isAnnotated(field, "FXML")) {
                    fromFxml.add(field.get(object));
                }
            } catch (IllegalAccessException ignored) {
                // inaccessible field
            }
        }
    }

    // ---------------------------------------------------------------- cells

    /**
     * Cells keep the text and look their old code gave them, where Swing's renderers run again with every
     * repaint: so the control makes new ones, unless one is being edited, which would lose what was typed.
     */
    private void renewCells(Node control) {
        Set<String> changed = new LinkedHashSet<String>();
        collectCells(control, changed, 0);
        boolean editing = control instanceof ListView ? ((ListView<?>) control).getEditingIndex() >= 0
                : control instanceof TableView ? ((TableView<?>) control).getEditingCell() != null
                : control instanceof TreeView ? ((TreeView<?>) control).getEditingItem() != null
                : ((TreeTableView<?>) control).getEditingCell() != null;
        FxCells.forgetSpares();
        if (!editing) {
            editing = !FxInternals.refresh(control);
        }
        for (String name : changed) {
            line(name + ": " + (editing ? "not rebuilt: its cells stay until " : "rebuilt: new cells in ")
                    + FxSteps.describe(control) + (editing ? " makes new ones, e.g. when it is scrolled" : ""));
        }
    }

    private void collectCells(Node in, Set<String> changed, int depth) {
        if (in instanceof IndexedCell && isTarget(in)) {
            changed.add(simpleName(in.getClass()));
        }
        if (in instanceof Parent && depth < MAX_DEPTH) {
            for (Node child : ((Parent) in).getChildrenUnmodifiable()) {
                collectCells(child, changed, depth + 1);
            }
        }
    }
}
