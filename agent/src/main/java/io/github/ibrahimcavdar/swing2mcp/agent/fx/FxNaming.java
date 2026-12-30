package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.ClassInfo;
import io.github.ibrahimcavdar.swing2mcp.agent.FxLoader;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;

import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.stage.Window;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Human-readable names, found in the same order as for Swing components: a label for the field (labelFor, or
 * to the left on the same row or directly above), accessible text, tooltip; then, as only JavaFX has it, the
 * prompt text. Built once per snapshot, on the JavaFX thread.
 */
final class FxNaming {

    private static final int MAX_LEFT_GAP = 250;
    private static final int MAX_ABOVE_GAP = 30;
    private static final int MAX_DEPTH = 500;

    /** The fields of application classes that can hold something on screen. */
    private static final ClassValue<Field[]> FIELDS = new ClassValue<Field[]>() {
        @Override
        protected Field[] computeValue(Class<?> type) {
            return fields(type);
        }
    };
    private static final Set<Class<?>> OPENED = Collections.synchronizedSet(
            Collections.newSetFromMap(new WeakHashMap<Class<?>, Boolean>()));
    /** Opens the application's modules to this adapter; set once, before the first request. */
    private static volatile FxLoader.Modules modules;

    private final Map<Node, Node> labels = new IdentityHashMap<Node, Node>();
    private final Map<Node, Integer> labelDistance = new IdentityHashMap<Node, Integer>();
    private final Set<Node> consumedLabels = Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>());
    /** A field that fills a scroll pane is laid out by it, so the pane is measured instead. */
    private final Map<Node, Node> boxes = new IdentityHashMap<Node, Node>();
    private final Map<Object, String> fieldNames = new IdentityHashMap<Object, String>();
    private final Set<Object> scannedOwners = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());

    static void openWith(FxLoader.Modules opener) {
        modules = opener;
    }

    /** Whether a class is the JDK's or JavaFX's own, not the application's. */
    static boolean isPlatformClass(Class<?> type) {
        return ClassInfo.isJdkClass(type) || type.getName().startsWith("javafx.");
    }

    /** Nodes that get their name from a nearby label rather than from their own text. */
    static boolean isField(Node node) {
        return node instanceof TextInputControl || node instanceof ComboBoxBase || node instanceof ChoiceBox
                || node instanceof ListView || node instanceof Spinner || node instanceof Slider
                || node instanceof TableView || node instanceof TreeTableView || node instanceof TreeView
                || FxLookalikes.isTextArea(node)
                || FxLookalikes.selected(node) != null && buttonName((Labeled) node) == null;
    }

    private static String labelText(Node label) {
        return Text.labelName(label instanceof Labeled ? FxText.of((Labeled) label)
                : FxText.plain(((javafx.scene.text.Text) label).getText()));
    }

    /** Pairs the labels under root with the fields they describe. */
    void index(Node root) {
        List<Node> found = new ArrayList<Node>();
        List<Node> fields = new ArrayList<Node>();
        collect(root, found, fields, 0);

        for (Node label : found) {
            Node target = label instanceof Label ? ((Label) label).getLabelFor() : null;
            if (target != null) {
                consumedLabels.add(label);
                if (!labels.containsKey(target)) {
                    labels.put(target, label);
                    labelDistance.put(target, -1);
                }
            }
        }

        for (Node label : found) {
            if (label instanceof Label && ((Label) label).getLabelFor() != null || Text.isBlank(labelText(label))) {
                continue;
            }
            Bounds lb = inScene(label);
            Node tile = clickable(label);
            Node best = null;
            int bestScore = Integer.MAX_VALUE;
            for (Node field : fields) {
                int score = score(lb, inScene(boxes.containsKey(field) ? boxes.get(field) : field));
                if (score >= 0 && score < bestScore && (tile == null || Pointer.isInside(field, tile))) {
                    best = field;
                    bestScore = score;
                }
            }
            if (best == null) {
                continue;
            }
            Integer previous = labelDistance.get(best);
            if (previous == null || (previous >= 0 && bestScore < previous)) {
                Node replaced = labels.put(best, label);
                if (replaced != null) {
                    consumedLabels.remove(replaced);
                }
                labelDistance.put(best, bestScore);
                consumedLabels.add(label);
            }
        }
    }

    /** The nearest thing to click on that a label lies in: it describes that, and what else is in it. */
    private static Node clickable(Node label) {
        Node at = FxWindows.container(label);
        while (at != null && !FxSnapshot.isClickable(at)) {
            at = FxWindows.container(at);
        }
        return at;
    }

    private static Bounds inScene(Node node) {
        return node.localToScene(node.getLayoutBounds());
    }

    /** Lower is better; -1 means "this label does not describe that field". */
    private static int score(Bounds label, Bounds field) {
        double labelCenterY = label.getMinY() + label.getHeight() / 2;
        boolean sameRow = labelCenterY >= field.getMinY() - 4 && labelCenterY <= field.getMaxY() + 4;
        double gapLeft = field.getMinX() - label.getMaxX();
        if (sameRow && gapLeft >= -4 && gapLeft <= MAX_LEFT_GAP) {
            return (int) Math.max(0, gapLeft);
        }
        double gapAbove = field.getMinY() - label.getMaxY();
        boolean alignedAbove = label.getMinX() >= field.getMinX() - 10 && label.getMinX() <= field.getMaxX();
        if (gapAbove >= -4 && gapAbove <= MAX_ABOVE_GAP && alignedAbove) {
            return 1000 + (int) Math.max(0, gapAbove);
        }
        return -1;
    }

    private void collect(Node node, List<Node> found, List<Node> fields, int depth) {
        if (!FxWindows.isVisible(node) || depth > MAX_DEPTH) {
            return;
        }
        if (node instanceof Label || node instanceof javafx.scene.text.Text) {
            found.add(node);
        } else if (isField(node)) {
            fields.add(node);
        }
        for (Node child : FxTree.children(node)) {
            if (node instanceof ScrollPane && isField(child)) {
                boxes.put(child, node);
            }
            collect(child, found, fields, depth + 1);
        }
    }

    /** Whether a label is only the name of a field, not something to use itself. */
    boolean isConsumed(Node label) {
        return consumedLabels.contains(label) && !FxSnapshot.isClickable(label);
    }

    /** The name of a field, or of anything else that has no text of its own; null if there is none. */
    String nameFor(Node node) {
        Node label = labels.get(node);
        if (label != null && !Text.isBlank(labelText(label))) {
            return labelText(label);
        }
        String accessible = node.getAccessibleText();
        if (!Text.isBlank(accessible) && !(node instanceof TextInputControl
                && accessible.equals(((TextInputControl) node).getText()))) {
            return FxText.plain(accessible);
        }
        String tooltip = FxText.tooltip(node);
        if (tooltip.length() > 0) {
            return tooltip;
        }
        String prompt = node instanceof TextInputControl ? ((TextInputControl) node).getPromptText()
                : node instanceof ComboBoxBase ? ((ComboBoxBase<?>) node).getPromptText()
                : node instanceof Spinner && ((Spinner<?>) node).getEditor() != null
                ? ((Spinner<?>) node).getEditor().getPromptText() : null;
        return Text.isBlank(prompt) ? null : Text.labelName(prompt);
    }

    /** Name for a button: its text, then its graphic's, its tooltip, its accessible text. */
    static String buttonName(Labeled button) {
        String text = FxText.of(button);
        if (text.length() == 0) {
            text = FxText.inside(button.getGraphic());
        }
        if (text.length() == 0) {
            text = FxText.tooltip(button);
        }
        if (text.length() == 0) {
            text = FxText.plain(button.getAccessibleText());
        }
        return text.length() == 0 ? null : text;
    }

    /** For messages: the text or name of one node (looks at the labels of its whole scene). */
    static String describingText(Node node) {
        if (isField(node) && node.getScene() != null) {
            FxNaming naming = new FxNaming();
            naming.index(node.getScene().getRoot());
            return naming.nameFor(node);
        }
        return node instanceof Labeled ? buttonName((Labeled) node)
                : node instanceof javafx.scene.text.Text ? FxText.plain(((javafx.scene.text.Text) node).getText())
                : null;
    }

    // ---------------------------------------------------------------- field=

    /** The Java field that holds the element, else its id: the fx:id, where the screen comes from FXML. */
    String fieldName(Object element) {
        String field = fieldNames.get(element);
        if (field != null) {
            return field;
        }
        String id = element instanceof Node ? ((Node) element).getId()
                : element instanceof MenuItem ? ((MenuItem) element).getId()
                : element instanceof Tab ? ((Tab) element).getId() : null;
        // a locator and the line are split at blanks; "list-view" is what the popup of a combo box calls its list
        return Text.isBlank(id) || id.indexOf(' ') >= 0 || id.equals("list-view") ? null : id;
    }

    /** Records which fields of a window or container of the application's hold which nodes and menu items. */
    void scanOwner(Object owner) {
        if (owner == null || !scannedOwners.add(owner)) {
            return;
        }
        for (Class<?> type = owner.getClass(); type != null && !isPlatformClass(type); type = type.getSuperclass()) {
            if (type.getName().startsWith("org.fxmisc.") || type.getName().startsWith("org.controlsfx.")) {
                continue; // the scroll pane's "content" would hide the name that the application gave
            }
            for (Field field : FIELDS.get(type)) {
                try {
                    Object value = field.get(owner);
                    if (value != null && !fieldNames.containsKey(value)) {
                        fieldNames.put(value, field.getName());
                    }
                } catch (Exception ignored) {
                    // inaccessible field; naming is best effort
                }
            }
        }
    }

    private static Field[] fields(Class<?> type) {
        List<Field> result = new ArrayList<Field>();
        try {
            open(type);
            for (Field field : type.getDeclaredFields()) {
                if (field.isSynthetic() || field.getName().indexOf('$') >= 0
                        || Modifier.isStatic(field.getModifiers()) || !holdsElement(field.getType())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    result.add(field);
                } catch (RuntimeException ignored) {
                    // InaccessibleObjectException: a module that could not be opened
                }
            }
        } catch (LinkageError ignored) {
            // NoClassDefFoundError for an optional field type
        }
        return result.toArray(new Field[0]);
    }

    /** Lets this adapter read the members that a class of the application's declares, if it is in a module. */
    static void open(Class<?> type) {
        if (modules != null && OPENED.add(type)) {
            modules.open(type);
        }
    }

    private static boolean holdsElement(Class<?> type) {
        return Node.class.isAssignableFrom(type) || MenuItem.class.isAssignableFrom(type)
                || Tab.class.isAssignableFrom(type) || TableColumnBase.class.isAssignableFrom(type)
                || Window.class.isAssignableFrom(type);
    }
}
