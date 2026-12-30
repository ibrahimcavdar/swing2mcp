package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Outline;
import io.github.ibrahimcavdar.swing2mcp.agent.RefRegistry;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Toolkit;

import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.SubScene;
import javafx.scene.canvas.Canvas;
import javafx.scene.chart.Chart;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckBoxTreeItem;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.DatePicker;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PopupControl;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.Separator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TablePositionBase;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToolBar;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCharacterCombination;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.paint.Color;
import javafx.scene.shape.Shape;
import javafx.scene.shape.Shape3D;
import javafx.scene.text.TextFlow;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Turns what JavaFX has on screen into the outline that is also written for a Swing application: the same
 * words, order and limits for the same screen. Must run on the JavaFX thread; one object per snapshot.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
final class FxSnapshot {

    static final int DEFAULT_ROWS = 10;
    /** Columns and characters per cell shown for a table; read_items gives the rest. */
    private static final int MAX_COLUMNS = 8;
    private static final int MAX_CELL = 40;
    private static final int MAX_DEPTH = 500;
    /** Components listed in one snapshot; more would only hide what the reader looks for. */
    private static final int MAX_COMPONENTS = 2000;

    private final RefRegistry refs;
    /** Rows of tables and items of lists shown; trees show twice as many rows. */
    private final int maxRows;
    private final boolean expandMenus;
    private final boolean collectEntries;
    private final Outline outline = new Outline();
    private final StringBuilder out = outline.text();
    private final FxNaming naming = new FxNaming();
    private final FxCells cells = new FxCells();
    private Node focusOwner;
    /** The menu bar that build() has written first. */
    private Node mainMenuBar;
    /** What the line that is being written describes: set by {@link #ref}, taken by {@link #line}. */
    private Object pending;
    /** Lines so far, with those left out. */
    private int lines;
    private int components;
    private boolean inCell;

    FxSnapshot(RefRegistry refs, Integer maxRows, boolean expandMenus, boolean collectEntries) {
        this.refs = refs;
        this.maxRows = maxRows == null ? DEFAULT_ROWS : maxRows;
        this.expandMenus = expandMenus;
        this.collectEntries = collectEntries;
    }

    /** All windows, or only one of them. */
    Outline windows(Window only) {
        try {
            List<Window> stages = FxWindows.stages();
            if (stages.isEmpty()) {
                out.append(Toolkit.NO_WINDOWS);
                return outline;
            }
            focusOwner = FxWindows.focusOwner();
            FxDialogs.Native system = FxDialogs.openNative();
            if (only == null && system != null) {
                out.append("NOTE: ").append(system.words()).append(" is open and blocks the other windows: ")
                        .append(FxDialogs.Native.WHY).append(".\n");
            } else if (only == null) {
                for (Window modal : FxWindows.modals()) {
                    note(modal, stages);
                }
            }
            for (Window window : stages) {
                if (only == null || window == only) {
                    window(window);
                }
            }
            if (only instanceof PopupWindow) {
                popup((PopupWindow) only, 0);
            }
            leftOut(0);
            return outline;
        } finally {
            cells.close();
        }
    }

    /** The inside of a JFXPanel, which Swing's snapshot shows. */
    Outline content(Node root) {
        try {
            Window window = FxWindows.windowOf(root);
            focusOwner = window != null && window.isFocused() ? root.getScene().getFocusOwner() : null;
            naming.index(root);
            inside(window, root, 0);
            leftOut(0);
            return outline;
        } finally {
            cells.close();
        }
    }

    // ---------------------------------------------------------------- windows

    private void note(Window modal, List<Window> stages) {
        List<Window> blocked = FxWindows.blockedBy(modal);
        String what = FxEmbedding.isShared() ? "the other JavaFX windows, not those of Swing" : "the other windows";
        if (blocked.size() < stages.size() - 1) {
            StringBuilder names = new StringBuilder();
            for (Window window : blocked) {
                names.append(names.length() > 0 ? ", " : "").append(FxWindows.role(window)).append(' ')
                        .append(Text.quote(FxWindows.title(window)));
            }
            what = names.length() == 0 ? "no other window" : names.toString();
        }
        out.append("NOTE: modal dialog ").append(Text.quote(FxWindows.title(modal))).append(" [ref=")
                .append(refs.refFor(modal)).append("] is open and blocks ").append(what).append(".\n");
    }

    private void window(Window window) {
        Node root = window.getScene() == null ? null : window.getScene().getRoot();
        naming.scanOwner(window);
        if (root != null) {
            naming.index(root);
        }
        line(0, header(window));
        if (root != null) {
            inside(window, root, 1);
        }
    }

    /** The menu bar, then open popups, then the rest: the order of a Swing window. */
    private void inside(Window window, Node root, int depth) {
        mainMenuBar = FxMenus.barIn(root, 0);
        if (mainMenuBar != null) {
            menuBar((MenuBar) mainMenuBar, depth);
        }
        if (window != null) {
            for (PopupWindow popup : FxWindows.popups(window)) {
                popup(popup, depth);
            }
        }
        visit(root, depth);
    }

    private String header(Window window) {
        StringBuilder sb = new StringBuilder(FxWindows.role(window));
        if (window instanceof Stage && !sb.toString().equals("window")) {
            sb.append(' ').append(Text.quote(FxWindows.title(window)));
        }
        sb.append(ref(window)).append(' ').append((int) window.getWidth()).append('x').append((int) window.getHeight());
        if (FxWindows.isModal(window)) {
            sb.append(" modal");
        }
        String type = FxDialogs.messageType(FxWindows.dialogPane(window));
        if (type != null) {
            sb.append(" messagebox=").append(type);
        }
        if (window.isFocused()) {
            sb.append(" active");
        }
        if (window instanceof Stage && ((Stage) window).isIconified()) {
            sb.append(" iconified");
        }
        return sb.append(classSuffix(window)).toString();
    }

    private void popup(PopupWindow popup, int depth) {
        if (popup instanceof ContextMenu) {
            ContextMenu menu = (ContextMenu) popup;
            if (isListedElsewhere(menu)) {
                return;
            }
            line(depth, "popupmenu" + ref(menu));
            menuItems(menu.getItems(), depth + 1);
            return;
        }
        Node root = popup.getScene() == null ? null : popup.getScene().getRoot();
        if (popup instanceof PopupControl && ((PopupControl) popup).getStyleClass().contains("combo-box-popup")) {
            line(depth, "popupmenu" + ref(popup));
        } else {
            line(depth, "window" + ref(popup) + " " + (int) popup.getWidth() + "x" + (int) popup.getHeight()
                    + classSuffix(popup));
        }
        if (root != null) {
            naming.scanOwner(popup);
            naming.index(root);
            visit(root, depth + 1);
        }
    }

    /** The popup of a menu that is open is shown under that menu, and so is that of a menu button. */
    private static boolean isListedElsewhere(ContextMenu menu) {
        if (menu.getOwnerNode() != null && !FxWindows.isShown(menu.getOwnerNode())) {
            return false; // on Alt, JavaFX 8 opens a menu of every menu bar, also of one in a tab that is not selected
        }
        // in a menu bar too the skin has menu buttons
        Menu above = menu.getItems().isEmpty() ? null : menu.getItems().get(0).getParentMenu();
        return above != null ? above.isShowing()
                : menu.getOwnerNode() instanceof MenuButton && ((MenuButton) menu.getOwnerNode()).isShowing();
    }

    // ---------------------------------------------------------------- the tree

    private void children(Node node, int depth) {
        for (Node child : FxTree.children(node)) {
            visit(child, depth);
        }
    }

    private void visit(Node node, int depth) {
        if (!FxWindows.isVisible(node) || depth > MAX_DEPTH || node instanceof ScrollBar
                || node instanceof Separator || node == mainMenuBar) {
            return;
        }
        if (node instanceof MenuBar) {
            menuBar((MenuBar) node, depth);
            return;
        }
        if (FxInternals.isSwingNode(node)) {
            line(depth, "panel SwingNode" + ref(node) + fieldSuffix(node));
            Object content = FxInternals.swingContent(node);
            if (content != null) {
                outline.slot(content, node == node.getScene().getFocusOwner(), depth + 1);
            }
            return;
        }
        String widget = widget(node);
        if (widget != null) {
            line(depth, widget);
            details(node, depth + 1);
            return;
        }
        if (node instanceof Labeled && !(node instanceof TitledPane)) {
            graphic((Labeled) node, depth); // a label used as a field's name, or without text
            return;
        }
        if (FxTree.isLeaf(node) || node instanceof Canvas || node instanceof Shape3D
                || node instanceof Shape && !(node instanceof javafx.scene.text.Text) && isClickable(node)) {
            painted(node, depth);
            return;
        }
        boolean custom = !FxNaming.isPlatformClass(node.getClass());
        if (custom) {
            naming.scanOwner(node);
        }
        if (!(node instanceof Parent) && !(node instanceof SubScene)) {
            return;
        }
        String header = containerHeader(node, custom);
        int before = out.length();
        int entries = outline.entries().size();
        int listed = components;
        if (header != null) {
            line(depth, header);
        }
        if (node instanceof TitledPane) {
            parts(((TitledPane) node).getGraphic(), null, depth + 1);
        }
        int afterHeader = lines;
        children(node, header == null ? depth : depth + 1);
        if (node instanceof ToolBar) {
            overflow((ToolBar) node, depth + 1);
        }
        boolean drawn = custom || node instanceof SubScene || isClickable(node);
        if ((lines == afterHeader || custom && isOnlyCanvas(node)) && drawn && !(node instanceof TitledPane)) {
            // nothing in it has a line of its own: shapes, images, drawing
            out.setLength(before);
            components = listed;
            while (outline.entries().size() > entries) {
                outline.entries().remove(outline.entries().size() - 1);
            }
            painted(node, depth);
        }
    }

    /** An application's pane around a canvas is what Swing has as one component that paints itself. */
    private static boolean isOnlyCanvas(Node node) {
        List<Node> inside = FxTree.children(node);
        return inside.size() == 1 && inside.get(0).getClass() == Canvas.class;
    }

    /** A node that a user sees, but whose inside cannot be read. */
    private void painted(Node node, int depth) {
        String name = FxTree.isLeaf(node) && node instanceof Chart ? FxText.plain(((Chart) node).getTitle()) : "";
        if (name.length() == 0) {
            String known = naming.nameFor(node);
            name = known == null ? "" : known;
        }
        String page = FxTree.webText(node);
        if (page.length() > 0) {
            line(depth, "custom " + className(node) + " " + Text.quote(page, 1000) + ref(node) + states(node)
                    + fieldSuffix(node));
            return;
        }
        String text = FxText.plain(customText(node));
        if (text.length() > 0) {
            line(depth, "custom " + className(node) + " " + Text.quote(text, 200) + ref(node) + states(node)
                    + fieldSuffix(node));
            return;
        }
        Bounds bounds = node.getLayoutBounds();
        line(depth, "custom " + className(node) + (name.length() == 0 ? "" : " " + Text.quote(name, 200)) + ref(node)
                + " " + (int) bounds.getWidth() + "x" + (int) bounds.getHeight()
                + " (custom-painted, use screenshot to see it)" + states(node) + fieldSuffix(node));
    }

    /** Whether the application takes clicks on a node that is no control. */
    static boolean isClickable(Node node) {
        return node.getOnMouseClicked() != null || node.getOnMousePressed() != null
                || node.getOnMouseReleased() != null || node.getOnDragDetected() != null;
    }

    /** Header line for containers worth showing; null for purely structural containers. */
    private String containerHeader(Node node, boolean custom) {
        if (node instanceof SplitPane) {
            SplitPane split = (SplitPane) node;
            boolean horizontal = split.getOrientation() == Orientation.HORIZONTAL;
            StringBuilder at = new StringBuilder();
            for (double position : split.getDividerPositions()) {
                at.append(at.length() > 0 ? "," : "")
                        .append(Math.round(position * (horizontal ? split.getWidth() : split.getHeight())));
            }
            return "splitpane " + (horizontal ? "horizontal" : "vertical") + ref(node) + " divider=" + at
                    + fieldSuffix(node);
        }
        if (node instanceof ToolBar) {
            return "toolbar" + ref(node);
        }
        if (node instanceof TitledPane) {
            TitledPane pane = (TitledPane) node;
            String title = FxNaming.buttonName(pane);
            return "group " + Text.quote(title == null ? "" : title) + ref(node) + classSuffix(node)
                    + (pane.isCollapsible() ? pane.isExpanded() ? " expanded" : " collapsed" : "")
                    + (node.isDisabled() ? " disabled" : "") + fieldSuffix(node);
        }
        return custom ? "panel " + className(node) + ref(node) + fieldSuffix(node) : null;
    }

    /** Items of a tool bar behind its ">>" button. */
    private void overflow(ToolBar bar, int depth) {
        List<Node> hidden = FxTree.overflow(bar);
        Node button = hidden.isEmpty() ? null : bar.lookup(".tool-bar-overflow-button");
        if (button == null || !button.isVisible()) {
            return;
        }
        StringBuilder names = new StringBuilder();
        for (Node item : hidden) {
            String name = item instanceof Labeled ? FxNaming.buttonName((Labeled) item) : FxText.inside(item);
            if (!Text.isBlank(name)) {
                names.append(names.length() > 0 ? ", " : "").append(Text.quote(name, 60));
            }
        }
        line(depth, "button \"More\"" + ref(button) + " opens the items that do not fit: [" + names + "]");
    }

    // ---------------------------------------------------------------- widgets

    /** One-line description for leaf widgets, or null if node is not a widget. */
    private String widget(Node node) {
        if (node instanceof ButtonBase) {
            return button((ButtonBase) node);
        }
        if (node instanceof TitledPane) {
            return null;
        }
        if (FxLookalikes.selected(node) != null) {
            String name = FxNaming.buttonName((Labeled) node);
            return "checkbox" + (name == null ? named(node) : " " + Text.quote(name)) + ref(node) + states(node)
                    + fieldSuffix(node);
        }
        if (node instanceof Labeled || node instanceof javafx.scene.text.Text) {
            String text = node instanceof Labeled ? FxText.of((Labeled) node)
                    : FxText.plain(((javafx.scene.text.Text) node).getText());
            if (text.length() == 0 && node instanceof Labeled && ((Labeled) node).getGraphic() != null
                    && FxText.tooltip(node).length() > 0) {
                return "image " + Text.quote(FxText.tooltip(node)) + ref(node);
            }
            if (FxText.isIcon(node instanceof Labeled ? ((Labeled) node).getText()
                    : ((javafx.scene.text.Text) node).getText())) {
                return image(node);
            }
            return naming.isConsumed(node) || text.length() == 0 ? null
                    : "label " + Text.quote(text, 200) + ref(node) + states(node) + fieldSuffix(node);
        }
        if (node instanceof TextFlow) {
            return flow((TextFlow) node);
        }
        if (node instanceof ImageView) {
            return image(node);
        }
        if (node instanceof TextInputControl) {
            return textWidget((TextInputControl) node);
        }
        if (FxLookalikes.isTextArea(node)) {
            return "textarea" + named(node) + ref(node) + " value=" + Text.quote(FxLookalikes.text(node), 300)
                    + (FxLookalikes.isEditable(node) ? "" : " readonly") + states(node) + fieldSuffix(node);
        }
        if (node instanceof ComboBoxBase || node instanceof ChoiceBox) {
            return comboBox(node);
        }
        if (node instanceof ListView) {
            ListView list = (ListView) node;
            return "list" + named(node) + ref(node) + " items=" + (list.getItems() == null ? 0 : list.getItems().size())
                    + selection(list.getSelectionModel() == null ? null : list.getSelectionModel().getSelectedIndices())
                    + states(node) + fieldSuffix(node);
        }
        if (node instanceof TableView) {
            TableView table = (TableView) node;
            TableView.TableViewSelectionModel model = table.getSelectionModel();
            return tableWidget(node, table.getItems() == null ? 0 : table.getItems().size(),
                    table.getVisibleLeafColumns().size(), model == null ? null : model.getSelectedIndices(),
                    model != null && model.isCellSelectionEnabled() ? model.getSelectedCells() : null);
        }
        if (node instanceof TreeTableView) {
            TreeTableView table = (TreeTableView) node;
            TreeTableView.TreeTableViewSelectionModel model = table.getSelectionModel();
            return tableWidget(node, table.getExpandedItemCount(), table.getVisibleLeafColumns().size(),
                    model == null ? null : model.getSelectedIndices(),
                    model != null && model.isCellSelectionEnabled() ? model.getSelectedCells() : null);
        }
        if (node instanceof TreeView) {
            TreeView tree = (TreeView) node;
            return "tree" + named(node) + ref(node) + " visibleRows=" + tree.getExpandedItemCount()
                    + selectedNode(tree) + states(node) + fieldSuffix(node);
        }
        if (node instanceof TabPane) {
            return tabs((TabPane) node);
        }
        if (node instanceof Spinner) {
            Spinner spinner = (Spinner) node;
            StringConverter converter = spinner.getValueFactory() == null ? null
                    : spinner.getValueFactory().getConverter();
            return "spinner" + named(node) + ref(node) + editorValue(spinner.getEditor(), spinner.getValue(), converter)
                    + states(node) + fieldSuffix(node);
        }
        if (node instanceof Slider) {
            Slider slider = (Slider) node;
            return "slider" + named(node) + ref(node) + " value=" + FxText.number(slider.getValue()) + " min="
                    + FxText.number(slider.getMin()) + " max=" + FxText.number(slider.getMax()) + states(node) + fieldSuffix(node);
        }
        if (node instanceof ProgressIndicator) {
            ProgressIndicator progress = (ProgressIndicator) node;
            return "progressbar" + ref(node) + " value=" + (progress.isIndeterminate() ? "indeterminate"
                    : Math.round(progress.getProgress() * 100) + "/100");
        }
        return null;
    }

    /** An image or an icon, if it has a name or can be clicked; the others are decoration. */
    private String image(Node node) {
        String name = naming.nameFor(node);
        return name != null ? "image " + Text.quote(name) + ref(node) + fieldSuffix(node)
                : isClickable(node) ? "image" + ref(node) + fieldSuffix(node) : null;
    }

    private String button(ButtonBase button) {
        StringBuilder sb = new StringBuilder(button instanceof CheckBox ? "checkbox"
                : button instanceof RadioButton ? "radio" : button instanceof ToggleButton ? "togglebutton" : "button");
        String name = FxNaming.buttonName(button);
        if (name != null) {
            sb.append(' ').append(Text.quote(name));
        } else if (button.getGraphic() != null || FxText.isIcon(button.getText())) {
            sb.append(" (icon only)");
        }
        sb.append(ref(button)).append(states(button));
        if (button instanceof Button && ((Button) button).isDefaultButton()) {
            sb.append(" default");
        }
        if (button instanceof MenuButton) {
            MenuButton menu = (MenuButton) button;
            sb.append(menu.isShowing() ? " (open)"
                    : expandMenus ? "" : " items=" + menu.getItems().size() + " (closed)");
        }
        return sb.append(fieldSuffix(button)).toString();
    }

    /** Text made of several parts is one label, unless there is something else in it, e.g. a link. */
    private String flow(TextFlow flow) {
        StringBuilder text = new StringBuilder();
        for (Node part : flow.getChildrenUnmodifiable()) {
            if (!(part instanceof javafx.scene.text.Text)) {
                return null;
            }
            text.append(((javafx.scene.text.Text) part).getText());
        }
        return Text.isBlank(text.toString()) ? null
                : "label " + Text.quote(FxText.plain(text.toString()), 200) + ref(flow) + states(flow) + fieldSuffix(flow);
    }

    private String textWidget(TextInputControl input) {
        boolean password = FxText.isPassword(input);
        StringBuilder sb = new StringBuilder(password ? "passwordfield" : input instanceof TextArea ? "textarea"
                : "textfield").append(named(input)).append(ref(input));
        String text = input.getText() == null ? "" : input.getText();
        if (password) {
            sb.append(" value=(").append(text.length()).append(" chars, hidden)");
        } else {
            sb.append(" value=").append(Text.quote(text, 300));
        }
        if (!input.isEditable()) {
            sb.append(" readonly");
        }
        return sb.append(states(input)).append(fieldSuffix(input)).toString();
    }

    private String comboBox(Node node) {
        StringBuilder sb = new StringBuilder("combobox").append(named(node)).append(ref(node));
        boolean editable = false;
        if (node instanceof DatePicker) {
            DatePicker picker = (DatePicker) node;
            sb.append(editorValue(picker.getEditor(), picker.getValue(), picker.getConverter())).append(" type=date");
            editable = picker.isEditable();
        } else if (node instanceof ColorPicker) {
            Color color = ((ColorPicker) node).getValue();
            sb.append(" value=").append(Text.quote(color == null ? "" : hex(color))).append(" type=color");
        } else if (node instanceof ComboBox) {
            ComboBox combo = (ComboBox) node;
            editable = combo.isEditable();
            sb.append(editable ? editorValue(combo.getEditor(), combo.getValue(), combo.getConverter())
                    : " value=" + Text.quote(FxCells.comboValue(combo).toString()));
            options(sb, combo.getItems(), combo, null);
        } else if (node instanceof ChoiceBox) {
            ChoiceBox box = (ChoiceBox) node;
            sb.append(" value=").append(Text.quote(FxCells.choice(box, box.getValue()).toString()));
            options(sb, box.getItems(), null, box);
        } else {
            // a picker of the application's or a library's
            sb.append(" value=").append(Text.quote(FxText.valueOf(((ComboBoxBase) node).getValue())));
            editable = ((ComboBoxBase) node).isEditable();
        }
        return sb.append(editable ? " editable" : "").append(states(node)).append(fieldSuffix(node)).toString();
    }

    private void options(StringBuilder sb, List<?> items, ComboBox combo, ChoiceBox box) {
        int count = items == null ? 0 : items.size();
        sb.append(" options=[");
        for (int i = 0; i < Math.min(count, maxRows); i++) {
            Object item = items.get(i);
            sb.append(i > 0 ? ", " : "").append(item instanceof Separator ? "----"
                    : Text.quote((combo != null ? cells.combo(combo, item) : FxCells.choice(box, item)).toString(), 60));
        }
        if (count > maxRows) {
            sb.append(", … ").append(count - maxRows).append(" more");
        }
        sb.append(']');
    }

    /** The value of a control with an editor, and what is typed there but not taken over yet. */
    private static String editorValue(TextInputControl editor, Object value, StringConverter converter) {
        String committed;
        try {
            committed = converter == null ? value == null ? "" : String.valueOf(value) : converter.toString(value);
        } catch (RuntimeException e) {
            committed = FxText.valueOf(value);
        }
        committed = committed == null ? "" : committed;
        String typed = editor == null || editor.getText() == null ? "" : editor.getText();
        return " value=" + Text.quote(committed) + (editor == null || typed.equals(committed) ? ""
                : " typed=" + Text.quote(typed, 100) + " (not committed)");
    }

    /** #3366cc, or #3366cc80 if it is not opaque. */
    static String hex(Color color) {
        String rgb = String.format("#%02x%02x%02x", Math.round(color.getRed() * 255),
                Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255));
        return color.isOpaque() ? rgb : rgb + String.format("%02x", Math.round(color.getOpacity() * 255));
    }

    private String tableWidget(Node table, int rows, int columns, List<Integer> selected, List<?> selectedCells) {
        StringBuilder sb = new StringBuilder("table").append(named(table)).append(ref(table)).append(" rows=")
                .append(rows).append(" cols=").append(columns).append(selection(selected));
        if (selectedCells != null && !selectedCells.isEmpty()) {
            TreeSet<Integer> cols = new TreeSet<Integer>();
            for (Object cell : selectedCells) {
                if (cell instanceof TablePositionBase && ((TablePositionBase) cell).getColumn() >= 0) {
                    cols.add(((TablePositionBase) cell).getColumn());
                }
            }
            if (!cols.isEmpty()) {
                sb.append(" selectedCols=[").append(ranges(new ArrayList<Integer>(cols), 20)).append(']');
            }
        }
        return sb.append(states(table)).append(fieldSuffix(table)).toString();
    }

    private String tabs(TabPane tabs) {
        StringBuilder sb = new StringBuilder("tabs").append(ref(tabs)).append(" tabs=[");
        Tab selected = tabs.getSelectionModel() == null ? null : tabs.getSelectionModel().getSelectedItem();
        for (int i = 0; i < tabs.getTabs().size(); i++) {
            Tab tab = tabs.getTabs().get(i);
            sb.append(i > 0 ? ", " : "").append(Text.quote(FxText.of(tab), 60));
            if (tab == selected) {
                sb.append("(selected)");
            } else if (tab.isDisabled()) {
                sb.append("(disabled)");
            }
        }
        return sb.append(']').append(fieldSuffix(tabs)).toString();
    }

    /** Extra indented lines for widgets with inner content (table rows, list items...). */
    private void details(Node node, int depth) {
        if (node instanceof TabPane) {
            for (Tab tab : ((TabPane) node).getTabs()) {
                parts(tab.getGraphic(), null, depth);
            }
            children(node, depth);
        } else if (node instanceof MenuButton) {
            if (((MenuButton) node).isShowing() || expandMenus) {
                menuItems(((MenuButton) node).getItems(), depth);
            }
        } else if (node instanceof TableView) {
            table((TableView) node, depth);
        } else if (node instanceof TreeTableView) {
            treeTable((TreeTableView) node, depth);
        } else if (node instanceof ListView) {
            list((ListView) node, depth);
        } else if (node instanceof TreeView) {
            tree((TreeView) node, depth);
        } else if (node instanceof Labeled && !(node instanceof ButtonBase)) {
            graphic((Labeled) node, depth - 1);
        }
    }

    /** What a label shows beside or instead of its text: only something with a line of its own is listed. */
    private void graphic(Labeled label, int depth) {
        if (label.getGraphic() != null) {
            visit(label.getGraphic(), depth);
        }
    }

    // ---------------------------------------------------------------- tables, lists, trees

    private void table(TableView table, int depth) {
        List<TableColumn> columns = new ArrayList<TableColumn>(table.getVisibleLeafColumns());
        columns(columns, depth);
        int rows = table.getItems() == null ? 0 : table.getItems().size();
        placeholder(rows, table.getPlaceholder(), depth);
        int first = first(table, rows, depth);
        int last = Math.min(rows, first + maxRows);
        for (int row = first; row < last; row++) {
            StringBuilder sb = new StringBuilder("row ").append(row).append(": ");
            for (int col = 0; col < Math.min(columns.size(), MAX_COLUMNS); col++) {
                sb.append(col > 0 ? " | " : "").append(cells.table(table, row, columns.get(col)).toString(MAX_CELL));
            }
            line(depth, sb.append(isSelected(table.getSelectionModel(), row) ? "  (selected)" : "").toString());
            controls(cells.onScreen(table).get(row), depth + 1);
        }
        moreControls(table, first, last, depth);
        rest(table, rows, last, columns.size(), depth);
        editor(table, table.getEditingCell(), columns, depth);
    }

    private void treeTable(TreeTableView table, int depth) {
        List<TreeTableColumn> columns = new ArrayList<TreeTableColumn>(table.getVisibleLeafColumns());
        columns(columns, depth);
        int rows = table.getExpandedItemCount();
        placeholder(rows, table.getPlaceholder(), depth);
        int first = first(table, rows, depth);
        int last = Math.min(rows, first + maxRows);
        for (int row = first; row < last; row++) {
            TreeItem item = table.getTreeItem(row);
            StringBuilder sb = new StringBuilder("row ").append(row).append(": ");
            for (int col = 0; col < Math.min(columns.size(), MAX_COLUMNS); col++) {
                sb.append(col > 0 ? " | " : "")
                        .append(cells.treeTable(table, row, columns.get(col)).toString(MAX_CELL));
            }
            sb.append(expansion(item));
            line(depth + Math.max(0, table.getTreeItemLevel(item)),
                    sb.append(isSelected(table.getSelectionModel(), row) ? "  (selected)" : "").toString());
            controls(cells.onScreen(table).get(row), depth + 1 + Math.max(0, table.getTreeItemLevel(item)));
        }
        moreControls(table, first, last, depth);
        rest(table, rows, last, columns.size(), depth);
        editor(table, table.getEditingCell(), columns, depth);
    }

    private void columns(List<? extends TableColumnBase> columns, int depth) {
        StringBuilder header = new StringBuilder("columns: ");
        for (int col = 0; col < Math.min(columns.size(), MAX_COLUMNS); col++) {
            header.append(col > 0 ? " | " : "").append(FxText.of((TableColumnBase<?, ?>) columns.get(col)));
        }
        if (columns.size() > MAX_COLUMNS) {
            header.append(" | … ").append(columns.size() - MAX_COLUMNS).append(" more columns");
        }
        line(depth, header.toString());
        for (TableColumnBase column : columns) {
            parts(column.getGraphic(), null, depth + 1);
        }
    }

    /** What an empty table or list shows instead of rows, if the application gave it something. */
    private void placeholder(int rows, Node placeholder, int depth) {
        if (rows == 0 && placeholder != null) {
            visit(placeholder, depth);
        }
    }

    private int first(javafx.scene.control.Control table, int rows, int depth) {
        int first = Math.min(cells.firstVisible(table), Math.max(0, rows - 1));
        if (first > 0) {
            line(depth, "… " + first + " rows above");
        }
        return first;
    }

    private void rest(Node table, int rows, int last, int columns, int depth) {
        if (last < rows || columns > MAX_COLUMNS) {
            line(depth, (last < rows ? "… " + (rows - last) + " more rows; " : "") + "read_items ref="
                    + refs.refFor(table) + " reads all rows and columns");
        }
    }

    /** A cell that is being edited: its editor is a node on screen, so it is listed and can be used. */
    private void editor(javafx.scene.control.Control table, TablePositionBase editing,
                        List<? extends TableColumnBase> columns, int depth) {
        if (editing == null || editing.getRow() < 0 || editing.getTableColumn() == null) {
            return;
        }
        IndexedCell cell = cells.cellAt(table, editing.getRow(), editing.getTableColumn());
        if (cell != null && cell.isEditing() && cell.getGraphic() != null) {
            int col = columns.indexOf(editing.getTableColumn());
            line(depth, "editing row " + editing.getRow() + " col " + col + " "
                    + Text.quote(FxText.of(editing.getTableColumn()), 60) + ":");
            visit(cell.getGraphic(), depth + 1);
        }
    }

    private void list(ListView list, int depth) {
        int size = list.getItems() == null ? 0 : list.getItems().size();
        placeholder(size, list.getPlaceholder(), depth);
        int first = Math.min(cells.firstVisible(list), Math.max(0, size - 1));
        int last = Math.min(size, first + maxRows);
        if (first > 0) {
            line(depth, "… " + first + " items above");
        }
        for (int i = first; i < last; i++) {
            FxCells.Shown shown = cells.list(list, i);
            line(depth, "item " + i + ": " + Text.quote(shown.text) + (shown.valueOnly ? FxCells.VALUE_ONLY : "")
                    + (isSelected(list.getSelectionModel(), i) ? " (selected)" : ""));
            controls(cells.onScreen(list).get(i), depth + 1);
        }
        moreControls(list, first, last, depth);
        if (last < size) {
            line(depth, "… " + (size - last) + " more items; read_items ref=" + refs.refFor(list) + " reads them");
        }
        IndexedCell editing = list.getEditingIndex() < 0 ? null : cells.onScreen(list).get(list.getEditingIndex());
        if (editing != null && editing.isEditing() && editing.getGraphic() != null) {
            line(depth, "editing item " + list.getEditingIndex() + ":");
            visit(editing.getGraphic(), depth + 1);
        }
    }

    /** The visible rows (around the first selected one), as indented nodes. */
    private void tree(TreeView tree, int depth) {
        int rows = tree.getExpandedItemCount();
        int limit = maxRows * 2;
        int first = 0;
        int lead = tree.getSelectionModel() == null ? -1 : tree.getSelectionModel().getSelectedIndex();
        if (lead >= limit) {
            first = Math.min(lead - limit / 2, Math.max(0, rows - limit));
        }
        int last = Math.min(rows, first + limit);
        if (first > 0) {
            line(depth, "… " + first + " rows above");
        }
        for (int row = first; row < last; row++) {
            TreeItem item = tree.getTreeItem(row);
            FxCells.Shown shown = cells.tree(tree, item, row);
            line(depth + Math.max(0, tree.getTreeItemLevel(item)), "node " + row + ": " + Text.quote(shown.text)
                    + (shown.valueOnly ? FxCells.VALUE_ONLY : "") + expansion(item)
                    + (isSelected(tree.getSelectionModel(), row) ? " (selected)" : ""));
            controls(cells.onScreen(tree).get(row), depth + 1 + Math.max(0, tree.getTreeItemLevel(item)));
        }
        moreControls(tree, first, last, depth);
        if (last < rows) {
            line(depth, "… " + (rows - last) + " more rows; read_items ref=" + refs.refFor(tree) + " reads them");
        }
        TreeItem editing = tree.getEditingItem();
        int row = editing == null ? -1 : tree.getRow(editing);
        IndexedCell cell = row < 0 ? null : cells.onScreen(tree).get(row);
        if (cell != null && cell.isEditing() && cell.getGraphic() != null) {
            line(depth, "editing node " + row + " " + Text.quote(path(tree, editing)) + ":");
            visit(cell.getGraphic(), depth + 1);
        }
    }

    private static String expansion(TreeItem item) {
        String state = item == null || item.isLeaf() ? "" : item.isExpanded() ? " expanded" : " collapsed";
        if (item instanceof CheckBoxTreeItem) {
            CheckBoxTreeItem box = (CheckBoxTreeItem) item;
            state += box.isIndeterminate() ? " indeterminate" : box.isSelected() ? " checked" : " unchecked";
        }
        return state;
    }

    private String path(TreeView tree, TreeItem item) {
        return new FxItemsTree(tree, cells).path(item);
    }

    private String selectedNode(TreeView tree) {
        if (tree.getSelectionModel() == null || tree.getSelectionModel().getSelectedItem() == null) {
            return "";
        }
        List<TreeItem> selected = new ArrayList<TreeItem>(tree.getSelectionModel().getSelectedItems());
        if (selected.size() <= 1) {
            return " selected=" + Text.quote(path(tree, (TreeItem) tree.getSelectionModel().getSelectedItem()));
        }
        StringBuilder sb = new StringBuilder(" selected=[");
        for (int i = 0; i < Math.min(5, selected.size()); i++) {
            sb.append(i > 0 ? ", " : "").append(selected.get(i) == null ? "\"\"" : Text.quote(path(tree, selected.get(i))));
        }
        return sb.append(selected.size() > 5 ? " (+" + (selected.size() - 5) + " more)" : "").append(']').toString();
    }

    private static boolean isSelected(javafx.scene.control.SelectionModel model, int index) {
        if (model instanceof TableView.TableViewSelectionModel
                && ((TableView.TableViewSelectionModel) model).isCellSelectionEnabled()
                || model instanceof TreeTableView.TreeTableViewSelectionModel
                && ((TreeTableView.TreeTableViewSelectionModel) model).isCellSelectionEnabled()) {
            // with cells selected, isSelected(row) asks for the whole row
            return ((javafx.scene.control.MultipleSelectionModel) model).getSelectedIndices().contains(index);
        }
        return model != null && model.isSelected(index);
    }

    // ---------------------------------------------------------------- controls inside cells, titles and headers

    /**
     * The controls in a row, below its line. A cell that shows nothing but one control is that control: a click
     * on the cell reaches it.
     */
    private void controls(IndexedCell<?> cell, int depth) {
        if (cell instanceof TableRow || cell instanceof TreeTableRow) {
            for (Node child : cell.getChildrenUnmodifiable()) {
                if (child instanceof IndexedCell) {
                    controls((IndexedCell<?>) child, depth);
                }
            }
        } else if (cell != null && !cell.isEditing() && cell.getGraphic() != null
                && !(cell.getGraphic() instanceof javafx.scene.control.Control && Text.isBlank(cell.getText()))) {
            parts(cell.getGraphic(), cell, depth);
        }
    }

    /** A locator also finds those in rows that are on screen but not listed. */
    private void moreControls(javafx.scene.control.Control control, int first, int last, int depth) {
        if (collectEntries) {
            for (java.util.Map.Entry<Integer, IndexedCell> row : cells.onScreen(control).entrySet()) {
                if (row.getKey() < first || row.getKey() >= last) {
                    controls(row.getValue(), depth + 1);
                }
            }
        }
    }

    /** What can be clicked inside a graphic: the text beside the graphic is part of another line. */
    private void parts(Node graphic, IndexedCell<?> cell, int depth) {
        if (graphic == null || graphic.getScene() == null || !FxWindows.isShown(graphic)) {
            return;
        }
        List<Node> controls = new ArrayList<Node>();
        FxItems.parts(graphic, cell == null ? null : graphic, new ArrayList<Node>(), controls, 0);
        inCell = cell != null;
        for (Node control : controls) {
            visit(control, depth);
        }
        inCell = false;
    }

    // ---------------------------------------------------------------- menus

    private void menuBar(MenuBar bar, int depth) {
        line(depth, "menubar" + ref(bar));
        menuItems(bar.getMenus(), depth + 1);
    }

    private void menuItems(List<? extends MenuItem> items, int depth) {
        for (MenuItem item : new ArrayList<MenuItem>(items)) {
            if (item.isVisible() && !(item instanceof SeparatorMenuItem)) {
                menuItem(item, depth);
            }
        }
    }

    private void menuItem(MenuItem item, int depth) {
        StringBuilder sb = new StringBuilder(item instanceof Menu ? "menu" : item instanceof CheckMenuItem
                ? "checkmenuitem" : item instanceof RadioMenuItem ? "radiomenuitem" : "menuitem");
        sb.append(' ').append(Text.quote(FxText.of(item))).append(ref(item));
        if (item.isDisable()) {
            sb.append(" disabled");
        }
        if (item instanceof CheckMenuItem) {
            sb.append(((CheckMenuItem) item).isSelected() ? " checked" : " unchecked");
        } else if (item instanceof RadioMenuItem) {
            sb.append(((RadioMenuItem) item).isSelected() ? " checked" : " unchecked");
        }
        if (item.getAccelerator() != null && !(item instanceof Menu)) {
            sb.append(" shortcut=").append(Text.quote(shortcut(item.getAccelerator())));
        }
        if (item instanceof Menu) {
            Menu menu = (Menu) item;
            if (!menu.isShowing() && !expandMenus) {
                line(depth, sb.append(" items=").append(menu.getItems().size()).append(" (closed)").toString());
                return;
            }
            line(depth, sb.append(menu.isShowing() ? " (open)" : "").toString());
            menuItems(menu.getItems(), depth + 1);
            return;
        }
        line(depth, sb.toString());
        if (item instanceof CustomMenuItem) {
            Node content = ((CustomMenuItem) item).getContent();
            if (content != null && !(content instanceof Labeled && !(content instanceof ButtonBase))
                    && content.getScene() != null && FxWindows.isShown(content)) {
                visit(content, depth + 1);
            }
        }
    }

    /** "shift ctrl R", as Swing writes a key stroke. */
    static String shortcut(KeyCombination keys) {
        boolean shortcut = isDown(keys.getShortcut());
        StringBuilder sb = new StringBuilder();
        sb.append(isDown(keys.getShift()) ? "shift " : "");
        sb.append(isDown(keys.getControl()) || shortcut && !Keys.MAC ? "ctrl " : "");
        sb.append(isDown(keys.getMeta()) || shortcut && Keys.MAC ? "meta " : "");
        sb.append(isDown(keys.getAlt()) ? "alt " : "");
        if (keys instanceof KeyCodeCombination) {
            String code = String.valueOf(((KeyCodeCombination) keys).getCode());
            return sb.append(code.startsWith("DIGIT") ? code.substring(5) : code).toString();
        }
        if (keys instanceof KeyCharacterCombination) {
            return sb.append(((KeyCharacterCombination) keys).getCharacter()).toString();
        }
        return keys.getName();
    }

    private static boolean isDown(KeyCombination.ModifierValue modifier) {
        return modifier == KeyCombination.ModifierValue.DOWN;
    }

    // ---------------------------------------------------------------- parts of a line

    private String states(Node node) {
        StringBuilder sb = new StringBuilder();
        if (node.isDisabled()) {
            sb.append(" disabled");
        }
        if (node instanceof CheckBox) {
            CheckBox box = (CheckBox) node;
            sb.append(box.isIndeterminate() ? " indeterminate" : box.isSelected() ? " checked" : " unchecked");
        } else if (node instanceof ToggleButton) {
            sb.append(((ToggleButton) node).isSelected() ? " checked" : " unchecked");
        } else if (FxLookalikes.selected(node) != null) {
            sb.append(FxLookalikes.selected(node) ? " checked" : " unchecked");
        }
        if (node == focusOwner || focusOwner != null && (node instanceof Spinner || node instanceof ComboBoxBase)
                && Pointer.isInside(focusOwner, node)) {
            sb.append(" focused");
        }
        return sb.toString();
    }

    private static String selection(List<Integer> selected) {
        List<Integer> indices = new ArrayList<Integer>();
        if (selected != null) {
            for (Integer index : new ArrayList<Integer>(selected)) {
                if (index != null && index >= 0) {
                    indices.add(index);
                }
            }
        }
        return indices.isEmpty() ? "" : " selected=[" + ranges(indices, 20) + "]";
    }

    /** "0,2-5,9"; at most max numbers or ranges, then "…". */
    static String ranges(List<Integer> indices, int max) {
        List<Integer> sorted = new ArrayList<Integer>(new TreeSet<Integer>(indices));
        StringBuilder sb = new StringBuilder();
        int parts = 0;
        for (int i = 0; i < sorted.size(); i++) {
            int start = sorted.get(i);
            while (i + 1 < sorted.size() && sorted.get(i + 1) == sorted.get(i) + 1) {
                i++;
            }
            if (parts == max) {
                sb.append(",…");
                break;
            }
            sb.append(parts > 0 ? "," : "").append(start).append(sorted.get(i) > start ? "-" + sorted.get(i) : "");
            parts++;
        }
        return sb.toString();
    }

    private String named(Node node) {
        String name = naming.nameFor(node);
        return name == null ? "" : " " + Text.quote(name);
    }

    private String ref(Object element) {
        pending = element;
        if (inCell && element instanceof Node) {
            FxCells.claim((Node) element, refs);
        }
        return " [ref=" + refs.refFor(element) + "]";
    }

    private String fieldSuffix(Object element) {
        String field = naming.fieldName(element);
        return field == null ? "" : " field=" + field;
    }

    /** " class=..." for an application's class. */
    private static String classSuffix(Object element) {
        return FxNaming.isPlatformClass(element.getClass()) ? "" : " class=" + className(element);
    }

    private static String className(Object element) {
        String name = element.getClass().getName();
        return name.substring(name.lastIndexOf('.') + 1);
    }

    /** Text that an application's own node offers the usual way: getText(), getLabel() or getTitle(). */
    private static String customText(Node node) {
        if (FxNaming.isPlatformClass(node.getClass())) {
            return null;
        }
        for (String name : new String[]{"getText", "getLabel", "getTitle"}) {
            try {
                java.lang.reflect.Method method = node.getClass().getMethod(name);
                if (method.getReturnType() == String.class) {
                    if (!java.lang.reflect.Modifier.isPublic(method.getDeclaringClass().getModifiers())) {
                        method.setAccessible(true); // public method of a non-public class
                    }
                    return (String) method.invoke(node);
                }
            } catch (NoSuchMethodException e) {
                // try the next name
            } catch (Throwable e) {
                return null; // the node's own code failed; show it as custom-painted
            }
        }
        return null;
    }

    private void line(int depth, String text) {
        lines++;
        boolean component = pending != null;
        if (component) {
            if (collectEntries) {
                outline.entry(pending, depth, text, naming.fieldName(pending), FxText.raw(pending));
            }
            components++;
        }
        pending = null;
        if (components > MAX_COMPONENTS && !collectEntries) {
            outline.leaveOut(text);
        } else {
            outline.line(depth, text);
        }
    }

    private void leftOut(int depth) {
        if (components > MAX_COMPONENTS && !collectEntries) {
            outline.line(depth, "… " + (components - MAX_COMPONENTS) + " more components are not listed: too many "
                    + "are on screen. A locator such as button \"Save\" finds them too, and wait_for sees them");
        }
    }
}
