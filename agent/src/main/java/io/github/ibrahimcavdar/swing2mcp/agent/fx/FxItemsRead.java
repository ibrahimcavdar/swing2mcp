package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import static io.github.ibrahimcavdar.swing2mcp.agent.Args.intParam;

import io.github.ibrahimcavdar.swing2mcp.agent.Text;

import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.collections.transformation.TransformationList;
import javafx.scene.Node;
import javafx.scene.control.CheckBoxTreeItem;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.DatePicker;
import javafx.scene.control.ListView;
import javafx.scene.control.MultipleSelectionModel;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SelectionModel;
import javafx.scene.control.Separator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TablePositionBase;
import javafx.scene.control.TableSelectionModel;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * read_items: tables, lists, trees and combo boxes page by page, in the format of the Swing adapter; also what
 * is selected in them, for the results of actions. On the JavaFX thread, one object per request.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
final class FxItemsRead {

    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 1000;
    /** Upper bounds for scanning big tables in find; they keep the UI thread responsive. */
    private static final int MAX_SCAN_CELLS = 500000;
    private static final long MAX_SCAN_MS = 3000;
    private static final int MAX_DEPTH = 500;

    private final Control control;
    private final FxCells cells = new FxCells();
    private final FxItemsTree tree;
    private final StringBuilder sb = new StringBuilder();
    private final int start;
    private final int limit;
    private final String find;
    private final long begun = System.nanoTime();
    /** The first entry that was only searched by its value, or -1. */
    private int unread = -1;
    /** Whether the time was over before a tree was read to the end. */
    private boolean cut;

    private int shown;
    private int matched;
    private int next = -1;

    private FxItemsRead(Control control, Map<String, String> p) {
        this.control = control;
        this.tree = FxItemsTree.isTree(control) ? new FxItemsTree(control, cells) : null;
        this.start = Math.max(0, intParam(p, "start", 0));
        this.limit = Math.min(MAX_LIMIT, Math.max(1, intParam(p, "limit", DEFAULT_LIMIT)));
        this.find = Text.isBlank(p.get("find")) ? null : p.get("find").trim().toLowerCase(Locale.ROOT);
    }

    static String read(Object element, Map<String, String> p) {
        if (element instanceof DatePicker || element instanceof ColorPicker) {
            throw new IllegalArgumentException(FxSteps.describe(element) + " has no list of items; select_option "
                    + "takes " + (element instanceof DatePicker ? "a date such as 2027-01-31"
                    : "a colour such as #3366cc"));
        }
        if (!FxItems.isVirtual(element) && !(element instanceof ComboBox) && !(element instanceof ChoiceBox)) {
            throw new IllegalArgumentException(FxSteps.describe(element) + " has no items; read_items reads tables, "
                    + "lists, trees and combo boxes");
        }
        FxItemsRead reader = new FxItemsRead((Control) element, p);
        try {
            return FxSteps.describe(element) + "\n" + reader.all(p);
        } finally {
            reader.close();
        }
    }

    private String all(Map<String, String> p) {
        if (control instanceof TableView) {
            table((TableView) control, p.get("columns"));
        } else if (control instanceof TreeTableView) {
            treeTable((TreeTableView) control, p);
        } else if (control instanceof ListView) {
            list((ListView) control);
        } else if (control instanceof TreeView) {
            sb.append("selection=").append(selectionMode(control)).append(" selected: ")
                    .append(selectionText()).append('\n');
            tree(p, null);
        } else {
            options();
        }
        return sb.toString();
    }

    private void close() {
        cells.close();
        if (tree != null) {
            tree.close();
        }
    }

    // ---------------------------------------------------------------- selection

    /** The selection of a list, table or tree for results, e.g. "items [0,2-3]", "2 nodes: ...", "nothing". */
    static String selectionText(Control control) {
        FxItemsRead reader = new FxItemsRead(control, java.util.Collections.<String, String>emptyMap());
        try {
            return reader.selectionText();
        } finally {
            reader.close();
        }
    }

    private String selectionText() {
        TreeSet<Integer> selected = selected(control);
        if (selected.isEmpty()) {
            return "nothing";
        }
        if (control instanceof TreeView) {
            StringBuilder text = new StringBuilder();
            text.append(selected.size()).append(selected.size() == 1 ? " node: " : " nodes: ");
            int count = 0;
            for (int row : selected) {
                if (count++ == 10) {
                    return text.append(" (+").append(selected.size() - 10).append(" more)").toString();
                }
                text.append(count > 1 ? ", " : "").append(Text.quote(row < tree.rows().size()
                        ? tree.path(tree.rows().get(row)) : ""));
            }
            return text.toString();
        }
        String text = (control instanceof ListView ? "item" : "row") + (selected.size() == 1 ? " " : "s ") + "["
                + FxSnapshot.ranges(new ArrayList<Integer>(selected), 20) + "]";
        SelectionModel model = model(control);
        return model instanceof TableSelectionModel && ((TableSelectionModel) model).isCellSelectionEnabled()
                ? cellsText(text, control instanceof TableView
                ? ((TableView) control).getSelectionModel().getSelectedCells()
                : ((TreeTableView) control).getSelectionModel().getSelectedCells()) : text;
    }

    /** Rows and columns as in Swing; JavaFX also allows a selection that is no block of rows and columns. */
    private static String cellsText(String rowsText, List<?> selected) {
        TreeSet<Integer> rows = new TreeSet<Integer>();
        TreeSet<Integer> cols = new TreeSet<Integer>();
        List<String> each = new ArrayList<String>();
        for (Object cell : selected) {
            TablePositionBase position = (TablePositionBase) cell;
            if (position != null && position.getRow() >= 0 && position.getColumn() >= 0) {
                rows.add(position.getRow());
                cols.add(position.getColumn());
                each.add("row " + position.getRow() + " col " + position.getColumn());
            }
        }
        if (each.isEmpty() || each.size() == rows.size() * cols.size()) {
            return rowsText + (cols.isEmpty() ? "" : " cols [" + FxSnapshot.ranges(new ArrayList<Integer>(cols), 20)
                    + "]");
        }
        String text = each.subList(0, Math.min(10, each.size())).toString();
        return "cells " + text + (each.size() > 10 ? " (+" + (each.size() - 10) + " more)" : "");
    }

    static SelectionModel model(Object control) {
        return control instanceof ListView ? ((ListView) control).getSelectionModel()
                : control instanceof TableView ? ((TableView) control).getSelectionModel()
                : control instanceof TreeTableView ? ((TreeTableView) control).getSelectionModel()
                : control instanceof TreeView ? ((TreeView) control).getSelectionModel()
                : control instanceof ComboBox ? ((ComboBox) control).getSelectionModel()
                : ((ChoiceBox) control).getSelectionModel();
    }

    /** The selected rows or items; in a table where single cells are selected, the rows with any. */
    static TreeSet<Integer> selected(Control control) {
        TreeSet<Integer> selected = new TreeSet<Integer>();
        MultipleSelectionModel model = (MultipleSelectionModel) model(control);
        if (model != null) {
            for (Object index : new ArrayList<Object>(model.getSelectedIndices())) {
                if (index != null && (Integer) index >= 0) {
                    selected.add((Integer) index);
                }
            }
        }
        return selected;
    }

    /** "single" or "multiple": what a user can select; "none" if the application took the selection away. */
    static String selectionMode(Control control) {
        MultipleSelectionModel model = (MultipleSelectionModel) model(control);
        return model == null ? "none" : model.getSelectionMode() == SelectionMode.MULTIPLE ? "multiple" : "single";
    }

    // ---------------------------------------------------------------- lists and combo boxes

    private void list(ListView list) {
        int size = FxItems.rows(list);
        int all = size(list.getItems());
        sb.append("items=").append(size);
        if (all != size) {
            sb.append(" (filtered: ").append(size).append(" of ").append(all).append(" items shown)");
        }
        sb.append(" selection=").append(selectionMode(list)).append(" selected: ").append(selectionText())
                .append('\n');
        TreeSet<Integer> selected = selected(list);
        for (int i = find == null ? start : 0; i < size; i++) {
            Object value = list.getItems().get(i);
            FxCells.Shown text = find != null && isLate(i) ? null : cells.list(list, i);
            if (isLeftOut(text, value, i)) {
                if (isTooLate(i)) {
                    break;
                }
                continue;
            }
            if (next >= 0) {
                break;
            }
            text = text == null ? cells.list(list, i) : text;
            sb.append("item ").append(i).append(": ").append(quote(text)).append(valueNote(value, text))
                    .append(selected.contains(i) ? " (selected)" : "").append('\n');
            shown++;
        }
        footer(find, "items");
    }

    /** Whether an entry is not on this page; sets next where the page is full. text null: only the value counts. */
    private boolean isLeftOut(FxCells.Shown text, Object value, int i) {
        if (find != null && !contains(text == null ? value == null ? "" : FxText.valueOf(value) : text.text)) {
            return true;
        }
        matched++;
        if (find != null && matched <= start) {
            return true;
        }
        if (shown == limit) {
            next = find == null ? i : matched - 1;
        }
        return false;
    }

    private boolean contains(String text) {
        return text.toLowerCase(Locale.ROOT).contains(find);
    }

    private long elapsedMs() {
        return (System.nanoTime() - begun) / 1000000;
    }

    /** Whether there is no time left to find out what each entry shows, so that from i on values are searched. */
    private boolean isLate(int i) {
        if (unread < 0 && elapsedMs() > FxItems.SEARCH_MS) {
            unread = i;
        }
        return unread >= 0;
    }

    private boolean isTooLate(int i) {
        if (elapsedMs() > MAX_SCAN_MS) {
            stopped(i);
            return true;
        }
        return false;
    }

    private void stopped(int i) {
        sb.append("… stopped searching at row ").append(i).append(" (table too big); use start\n");
    }

    private void options() {
        ComboBox combo = control instanceof ComboBox ? (ComboBox) control : null;
        ChoiceBox box = combo == null ? (ChoiceBox) control : null;
        List<?> items = combo != null ? combo.getItems() : box.getItems();
        int size = items == null ? 0 : items.size();
        SelectionModel model = model(control);
        int selected = model == null ? -1 : model.getSelectedIndex();
        sb.append("options=").append(size).append(" value=").append(quote(value(control))).append('\n');
        for (int i = find == null ? start : 0; i < size; i++) {
            Object item = items.get(i);
            FxCells.Shown text = find != null && isLate(i) ? null : option(cells, control, item);
            if (isLeftOut(text, item, i)) {
                continue;
            }
            if (next >= 0) {
                break;
            }
            text = text == null ? option(cells, control, item) : text;
            sb.append("option ").append(i).append(": ").append(item instanceof Separator ? "----" : quote(text))
                    .append(i == selected ? " (selected)" : "").append('\n');
            shown++;
        }
        footer(find, "options");
    }

    /** What an item of a combo box or choice box looks like in its list. */
    static FxCells.Shown option(FxCells cells, Control control, Object item) {
        return item instanceof Separator ? new FxCells.Shown("", false)
                : control instanceof ComboBox ? cells.combo((ComboBox) control, item)
                : FxCells.choice((ChoiceBox) control, item);
    }

    /** The value a combo box or choice box shows. */
    static FxCells.Shown value(Control control) {
        if (control instanceof ChoiceBox) {
            return FxCells.choice((ChoiceBox) control, ((ChoiceBox) control).getValue());
        }
        ComboBox combo = (ComboBox) control;
        if (!combo.isEditable() || combo.getValue() == null) {
            return FxCells.comboValue(combo);
        }
        StringConverter converter = combo.getConverter();
        try {
            return new FxCells.Shown(FxText.oneLine(converter == null ? String.valueOf(combo.getValue())
                    : converter.toString(combo.getValue())), false);
        } catch (RuntimeException e) {
            return new FxCells.Shown(FxText.oneLine(FxText.valueOf(combo.getValue())), true);
        }
    }

    // ---------------------------------------------------------------- tables

    private void table(TableView table, String columnSpec) {
        int rows = FxItems.rows(table);
        List<Integer> cols = tableHead(rows, size(table.getItems()), table.getSortOrder(), columnSpec);
        for (int row = find == null ? start : 0; row < rows; row++) {
            if (row(row, cols)) {
                break;
            }
        }
        footer(find, "rows");
    }

    private void treeTable(TreeTableView table, Map<String, String> p) {
        int rows = FxItems.rows(table);
        List<Integer> cols = tableHead(rows, rows, table.getSortOrder(), p.get("columns"));
        if (!Text.isBlank(p.get("path"))) {
            tree(p, cols);
            return;
        }
        for (int row = find == null ? start : 0; row < Math.min(rows, tree.rows().size()); row++) {
            if (row(row, cols)) {
                break;
            }
        }
        footer(find, "rows");
    }

    private List<Integer> tableHead(int rows, int allRows, List<? extends TableColumnBase> order, String columnSpec) {
        List<TableColumnBase> columns = FxItems.columns(control);
        sb.append("rows=").append(rows).append(" cols=").append(columns.size());
        if (allRows != rows) {
            sb.append(" (filtered: ").append(rows).append(" of ").append(allRows).append(" rows shown)");
        }
        if (!order.isEmpty()) {
            TableColumnBase by = order.get(0);
            int index = columns.indexOf(by);
            Object type = by instanceof TableColumn ? ((TableColumn) by).getSortType()
                    : ((TreeTableColumn) by).getSortType();
            sb.append(" sorted by ").append(index >= 0 ? "column " + index
                    : "hidden column " + Text.quote(FxText.of(by), 60)).append(' ')
                    .append(String.valueOf(type).toLowerCase(Locale.ROOT));
        }
        sb.append(" selection=").append(selectionMode(control)).append(" selected: ").append(selectionText());
        sb.append('\n');
        List<Integer> cols = columns(columns, columnSpec);
        sb.append("columns: ");
        for (int i = 0; i < cols.size(); i++) {
            sb.append(i > 0 ? " | " : "").append(cols.get(i)).append(' ')
                    .append(FxText.oneLine(FxText.of(columns.get(cols.get(i)))));
        }
        sb.append('\n');
        return cols;
    }

    /** One row of a table, if it is on this page; returns whether that was the last one to look at. */
    private boolean row(int row, List<Integer> cols) {
        List<TableColumnBase> columns = FxItems.columns(control);
        boolean hit = find == null;
        for (int col = 0; !hit && col < columns.size(); col++) {
            hit = contains(isLate(row) ? rawText(columns.get(col), row)
                    : FxItems.text(control, cells, row, col).text);
        }
        if (!hit) {
            if ((long) (row + 1) * columns.size() > MAX_SCAN_CELLS || elapsedMs() > MAX_SCAN_MS) {
                stopped(row);
                return true;
            }
            return false;
        }
        matched++;
        if (find != null && matched <= start) {
            return false;
        }
        if (shown == limit) {
            next = find == null ? row : matched - 1;
            return true;
        }
        TreeItem item = tree == null ? null : tree.rows().get(row);
        if (item != null) {
            indent(tree.level(item));
        }
        sb.append("row ").append(row);
        int source = tree == null ? sourceRow(((TableView) control).getItems(), row) : row;
        if (source != row) {
            sb.append(" (model ").append(source).append(')');
        }
        sb.append(": ");
        for (int i = 0; i < cols.size(); i++) {
            FxCells.Shown text = FxItems.text(control, cells, row, cols.get(i));
            sb.append(i > 0 ? " | " : "").append(text)
                    .append(valueNote(FxItems.rawValue(columns.get(cols.get(i)), row), text));
        }
        sb.append(item == null ? "" : state(item)).append(isSelected(row) ? "  (selected)" : "").append('\n');
        shown++;
        return false;
    }

    private Object rawOf(TableColumnBase column, TreeItem item) {
        try {
            return column.getCellData((Object) item);
        } catch (RuntimeException e) {
            return null; // the application's value factory fails for this row
        }
    }

    private String rawText(TableColumnBase column, int row) {
        // by the item: JavaFX would look for a tree's row from the top, for each cell
        Object value = tree == null ? FxItems.rawValue(column, row) : rawOf(column, tree.rows().get(row));
        return value == null ? "" : FxText.valueOf(value);
    }

    private TreeSet<Integer> selectedRows;

    private boolean isSelected(int row) {
        if (selectedRows == null) {
            selectedRows = selected(control);
        }
        return selectedRows.contains(row);
    }

    /** Columns by index or name ("0,2" or "Name,City"); all when blank. */
    static List<Integer> columns(List<TableColumnBase> columns, String spec) {
        List<Integer> cols = new ArrayList<Integer>();
        if (Text.isBlank(spec)) {
            for (int col = 0; col < columns.size(); col++) {
                cols.add(col);
            }
            return cols;
        }
        for (String part : spec.split(",")) {
            String name = part.trim();
            int found = -1;
            if (name.matches("\\d{1,9}")) {
                found = Integer.parseInt(name) < columns.size() ? Integer.parseInt(name) : -1;
            } else {
                for (int col = 0; found < 0 && col < columns.size(); col++) {
                    found = FxItems.isColumn(columns.get(col), name) ? col : -1;
                }
            }
            if (found < 0) {
                throw new IllegalArgumentException("No column " + Text.quote(name));
            }
            cols.add(found);
        }
        return cols;
    }

    /** What one cell shows, and nothing else: for callers that compare it. Column by index or name. */
    static String cell(Object element, Map<String, String> p) {
        if (!(element instanceof TableView || element instanceof TreeTableView)) {
            throw new IllegalArgumentException(FxSteps.describe(element) + " is not a table");
        }
        Control table = (Control) element;
        if (Text.isBlank(p.get("row")) || Text.isBlank(p.get("col"))) {
            throw new IllegalArgumentException("Missing parameter: row and col");
        }
        int row = intParam(p, "row", -1);
        if (row < 0 || row >= FxItems.rows(table)) {
            throw new IllegalArgumentException("No row " + row + ": " + FxSteps.describe(table) + " has "
                    + FxItems.rows(table) + " rows");
        }
        FxCells cells = new FxCells();
        try {
            return FxItems.text(table, cells, row, columns(FxItems.columns(table), p.get("col")).get(0)).toString();
        } finally {
            cells.close();
        }
    }

    // ---------------------------------------------------------------- filtered and sorted

    /** How many entries there are without the application's filter. */
    private static int size(ObservableList<?> items) {
        ObservableList<?> at = items;
        for (int i = 0; i < 20 && (at instanceof FilteredList || at instanceof SortedList); i++) {
            at = ((TransformationList) at).getSource();
        }
        return at == null ? 0 : at.size();
    }

    private static int sourceRow(ObservableList<?> items, int row) {
        ObservableList<?> at = items;
        int index = row;
        for (int i = 0; i < 20 && (at instanceof FilteredList || at instanceof SortedList); i++) {
            index = ((TransformationList) at).getSourceIndex(index);
            at = ((TransformationList) at).getSource();
        }
        return index;
    }

    // ---------------------------------------------------------------- trees

    /** Whether some node of the page may have children that were not asked for. */
    private boolean unknownChildren;
    private int walked;

    /**
     * Without path: the visible rows, as on screen. With path: that node and its descendants to depth levels
     * (collapsed nodes included, nothing gets expanded). With cols, a line has the columns of a table.
     */
    private void tree(Map<String, String> p, List<Integer> cols) {
        String path = p.get("path");
        if (Text.isBlank(path)) {
            List<TreeItem> rows = tree.rows();
            sb.append("visibleRows=").append(rows.size()).append('\n');
            for (int row = start; row < rows.size(); row++) {
                TreeItem item = rows.get(row);
                if (find != null && !contains(searched(item, row, null))) {
                    if (isTooLate(row)) {
                        break;
                    }
                    continue;
                }
                if (shown == limit) {
                    next = row;
                    break;
                }
                indent(tree.level(item));
                sb.append("node ").append(row).append(": ");
                nodeLine(item, null);
                shown++;
            }
            footer(null, "rows");
            if (find != null) {
                sb.append("(find searches visible rows only; give path to search inside collapsed nodes)\n");
            }
        } else {
            walk(tree.find(path, false), 0, Math.max(0, Math.min(MAX_DEPTH, intParam(p, "depth", 1))), cols);
            if (matched > shown) {
                sb.append("… ").append(matched - shown)
                        .append(" more nodes; raise limit or give a deeper path\n");
            }
            lateNote();
        }
        if (unknownChildren) {
            sb.append("(children=? : the node may load them when asked, so it was not; expand_node loads them)\n");
        }
    }

    private String searched(TreeItem item, int i, List<Integer> cols) {
        if (isLate(i)) {
            return FxText.valueOf(item.getValue());
        }
        if (cols == null) {
            return tree.text(item).text;
        }
        StringBuilder all = new StringBuilder();
        for (TableColumnBase column : FxItems.columns(control)) {
            all.append(tree.text(item, (TreeTableColumn) column).text).append('\n');
        }
        return all.toString();
    }

    private void walk(TreeItem item, int level, int depth, List<Integer> cols) {
        if (find == null || contains(searched(item, walked++, cols))) {
            matched++;
            if (shown < limit) {
                indent(level);
                nodeLine(item, cols);
                shown++;
            }
        }
        List<TreeItem> children = level >= depth ? null : tree.children(item);
        if (children != null) {
            for (TreeItem child : children) {
                if (elapsedMs() > MAX_SCAN_MS) {
                    cut = true;
                    return;
                }
                walk(child, level + 1, depth, cols);
            }
        }
    }

    private void nodeLine(TreeItem item, List<Integer> cols) {
        if (cols == null) {
            sb.append(quote(tree.text(item)));
        } else {
            List<TableColumnBase> columns = FxItems.columns(control);
            for (int i = 0; i < cols.size(); i++) {
                TreeTableColumn column = (TreeTableColumn) columns.get(cols.get(i));
                FxCells.Shown text = tree.text(item, column);
                sb.append(i > 0 ? " | " : "").append(text).append(valueNote(rawOf(column, item), text));
            }
        }
        sb.append(state(item));
        int row = tree.row(item);
        sb.append(row >= 0 && isSelected(row) ? " (selected)" : "").append('\n');
    }

    private String state(TreeItem item) {
        String state = "";
        if (!item.isLeaf()) {
            List<TreeItem> children = tree.children(item);
            unknownChildren |= children == null;
            state = (item.isExpanded() ? " expanded" : " collapsed") + " children="
                    + (children == null ? "?" : String.valueOf(children.size()));
        }
        if (item instanceof CheckBoxTreeItem) {
            CheckBoxTreeItem box = (CheckBoxTreeItem) item;
            state += box.isIndeterminate() ? " indeterminate" : box.isSelected() ? " checked" : " unchecked";
        }
        return state;
    }

    // ---------------------------------------------------------------- parts of a line

    private static String quote(FxCells.Shown text) {
        return Text.quote(text.text) + (text.valueOnly ? FxCells.VALUE_ONLY : "");
    }

    /**
     * " (value=...)" when the value reads differently from the text shown. Not for a value without a text of
     * its own ("Order@1b2c3d"), which JavaFX applications often have in their lists and columns.
     */
    static String valueNote(Object value, FxCells.Shown text) {
        if (value == null || value instanceof Boolean || value instanceof Node || text.valueOnly) {
            return "";
        }
        String raw;
        try {
            raw = value instanceof java.util.Date ? iso((java.util.Date) value)
                    : FxText.oneLine(String.valueOf(value));
            if (raw.trim().equals(text.text.trim())
                    || raw.equals(value.getClass().getName() + "@" + Integer.toHexString(value.hashCode()))) {
                return "";
            }
        } catch (RuntimeException e) { // the application's toString
            return "";
        }
        return " (value=" + Text.quote(raw, 80) + ")";
    }

    /** 2024-12-12, or 2024-12-12T08:30:00 when the time is not midnight. */
    private static String iso(java.util.Date date) {
        String full = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(date);
        return full.endsWith("T00:00:00") ? full.substring(0, 10) : full;
    }

    private void indent(int level) {
        for (int i = 0; i < level; i++) {
            sb.append("  ");
        }
    }

    private void footer(String find, String what) {
        if (shown == 0) {
            sb.append(find != null ? "(no " + what + " contain the text)\n" : "(no " + what + ")\n");
        }
        if (next >= 0) {
            sb.append("… more ").append(what).append("; continue with start=").append(next).append('\n');
        }
        lateNote();
    }

    private void lateNote() {
        if (unread >= 0) {
            sb.append("(it is big: from entry ").append(unread)
                    .append(" on only the values were searched, not the text shown)\n");
        }
        if (cut) {
            sb.append("(it is big: not everything was read)\n");
        }
    }
}
