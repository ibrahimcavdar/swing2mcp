package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Args;
import io.github.ibrahimcavdar.swing2mcp.agent.Locators;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.NotReady;

import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Rows, items and nodes of lists, tables and trees: finding one, and its place for the mouse ({@link #spot}).
 * read_items is in {@link FxItemsRead}, select_option and expand_node are in {@link FxItemsSelect}, nodes of
 * trees in {@link FxItemsTree}.
 *
 * <p>Texts come from {@link FxCells}, one object per request, closed in a finally. Reading never scrolls,
 * loads or expands. Acting scrolls first, and only if the place is not in view. {@code scrollTo} of a table
 * throws if the application's cell factory does.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
final class FxItems {

    /** How long the texts of a table are searched before only its values are: the UI stands still meanwhile. */
    static final long SEARCH_MS = 1500;

    /** The next layout may show the row all the same, but each try may call the application's error handling. */
    private static final int MAX_FAILURES = 3;
    private static int failures;

    private final Locators locators;

    FxItems(Locators locators) {
        this.locators = locators;
    }

    /** On the JavaFX thread. */
    static String read(Object element, Map<String, String> params) {
        return FxItemsRead.read(element, params);
    }

    /** On the JavaFX thread. */
    static String cell(Object element, Map<String, String> params) {
        return FxItemsRead.cell(element, params);
    }

    Result select(Map<String, String> params) throws Exception {
        return new FxItemsSelect(locators).select(params);
    }

    Result expand(Map<String, String> params) throws Exception {
        return new FxItemsSelect(locators).expand(params);
    }

    /** Lists, tables and trees: they have cells only for the entries in view. */
    static boolean isVirtual(Object element) {
        return element instanceof ListView || element instanceof TableView || element instanceof TreeTableView
                || element instanceof TreeView;
    }

    // ---------------------------------------------------------------- where an entry is

    /**
     * On the JavaFX thread: where to use the mouse for the row, item, node or column header that row, col,
     * value and header name, scrolled into view; null if they name none. The node of the spot is the cell,
     * its point the text in it (what a user aims at: beside it may be a check box or the arrow of a tree).
     * before is what the same question found last, or null: that row is looked at first.
     */
    static Pointer.Spot spot(Node control, Map<String, String> params, Pointer.Spot before) {
        Integer row = Args.optInt(params, "row");
        String value = Text.isBlank(params.get("value")) ? null : params.get("value");
        FxCells cells = new FxCells();
        try {
            if ("true".equalsIgnoreCase(params.get("header"))) {
                if (!(control instanceof TableView || control instanceof TreeTableView)) {
                    throw new IllegalArgumentException("header=true needs a table with a column header");
                }
                Integer col = column(control, params.get("col"));
                return header((Control) control, col == null ? 0 : col);
            }
            Integer col = column(control, params.get("col"));
            if (row == null && value == null) {
                return null;
            }
            if (control instanceof TableView || control instanceof TreeTableView) {
                Control table = (Control) control;
                int column = col == null ? 0 : col;
                if (value != null) {
                    int[] found = before != null && before.row < rows(table) && before.col < columns(table).size()
                            && matches(text(table, cells, before.row, before.col).text, value)
                            ? new int[]{before.row, before.col} : locate(table, cells, value, col);
                    row = found[0];
                    column = found[1];
                }
                Args.checkIndex(row, rows(table), "row");
                Args.checkIndex(column, columns(table).size(), "col");
                String text = text(table, cells, row, column).toString(60);
                return bring(table, row, column, " row " + row + " col " + column + " " + Text.quote(text));
            }
            if (control instanceof ListView) {
                ListView list = (ListView) control;
                row = value != null ? findListItem(list, cells, value) : row;
                Args.checkIndex(row, rows(list), "row");
                return bring(list, row, -1, " item " + row + " " + Text.quote(cells.list(list, row).toString(60)));
            }
            if (control instanceof TreeView) {
                TreeView tree = (TreeView) control;
                if (value != null) {
                    FxItemsTree nodes = new FxItemsTree(tree, cells);
                    row = nodes.shownRow(nodes.find(value, true));
                }
                Args.checkIndex(row, rows(tree), "row");
                return bring(tree, row, -1,
                        " node " + Text.quote(cells.tree(tree, tree.getTreeItem(row), row).toString(60)));
            }
            return null;
        } finally {
            cells.close();
        }
    }

    static int rows(Control control) {
        return control instanceof TableView ? size(((TableView) control).getItems())
                : control instanceof TreeTableView ? ((TreeTableView) control).getExpandedItemCount()
                : control instanceof ListView ? size(((ListView) control).getItems())
                : ((TreeView) control).getExpandedItemCount();
    }

    private static int size(List<?> items) {
        return items == null ? 0 : items.size();
    }

    /** The columns a user sees, from left to right; of a column with parts, the parts. */
    static List<TableColumnBase> columns(Control table) {
        return table instanceof TableView ? ((TableView) table).getVisibleLeafColumns()
                : ((TreeTableView) table).getVisibleLeafColumns();
    }

    /** The column an action is aimed at: its position or its header text; null when none is given. */
    static Integer column(Node control, String spec) {
        if (Text.isBlank(spec)) {
            return null;
        }
        String given = spec.trim();
        if (given.matches("-?\\d+")) {
            return Args.optInt(java.util.Collections.singletonMap("col", given), "col");
        }
        if (!(control instanceof TableView || control instanceof TreeTableView)) {
            throw new IllegalArgumentException("Parameter col must be a number: " + spec);
        }
        List<TableColumnBase> columns = columns((Control) control);
        for (int i = 0; i < columns.size(); i++) {
            if (isColumn(columns.get(i), given)) {
                return i;
            }
        }
        throw new IllegalArgumentException("No column " + Text.quote(given));
    }

    /** By the whole header, or by that of the column alone if it is inside another one. */
    static boolean isColumn(TableColumnBase<?, ?> column, String name) {
        return matches(FxText.of(column), name) || matches(FxText.plain(column.getText()), name);
    }

    static FxCells.Shown text(Control table, FxCells cells, int row, int column) {
        return table instanceof TableView
                ? cells.table((TableView) table, row, (TableColumn) columns(table).get(column))
                : cells.treeTable((TreeTableView) table, row, (TreeTableColumn) columns(table).get(column));
    }

    static boolean matches(String text, String wanted) {
        return text.trim().equalsIgnoreCase(wanted.trim());
    }

    static boolean isValue(Object raw, String wanted) {
        return raw != null && matches(FxText.valueOf(raw), wanted);
    }

    /**
     * {@link #findCell}, or in a TreeTableView the row at a path such as "Root/Child", whose ancestors are
     * expanded on the way.
     */
    static int[] locate(Control table, FxCells cells, String value, Integer onlyCol) {
        try {
            return findCell(table, cells, value, onlyCol);
        } catch (IllegalArgumentException e) {
            if (!(table instanceof TreeTableView)) {
                throw e;
            }
            FxItemsTree nodes = new FxItemsTree(table, cells);
            try {
                if (!nodes.isPath(value)) {
                    throw new IllegalArgumentException(e.getMessage()
                            + "; a row inside a collapsed one is found by its path, e.g. \"Root/Child\"");
                }
                return new int[]{nodes.shownRow(nodes.find(value, true)), onlyCol == null ? 0 : onlyCol};
            } finally {
                nodes.close();
            }
        }
    }

    /** First row with a cell whose shown text (or value) equals value; [row, col]. */
    static int[] findCell(Control table, FxCells cells, String value, Integer onlyCol) {
        List<TableColumnBase> columns = columns(table);
        int rows = rows(table);
        long end = System.nanoTime() + SEARCH_MS * 1000000;
        int unread = -1;
        for (int row = 0; row < rows; row++) {
            if (unread < 0 && System.nanoTime() > end) {
                unread = row;
            }
            for (int col = 0; col < columns.size(); col++) {
                if (onlyCol != null && col != onlyCol) {
                    continue;
                }
                if (unread < 0 && matches(text(table, cells, row, col).text, value)
                        || isValue(rawValue(columns.get(col), row), value)) {
                    return new int[]{row, col};
                }
            }
        }
        throw new IllegalArgumentException("No table cell shows " + Text.quote(value)
                + (onlyCol != null ? " in column " + onlyCol : "") + "; read_items lists the rows"
                + (unread < 0 ? "" : " (the table is big: from row " + unread
                + " on only the values were compared, not the text shown)"));
    }

    static Object rawValue(TableColumnBase column, int row) {
        try {
            return column.getCellData(row);
        } catch (RuntimeException e) {
            return null; // the application's value factory fails for this row
        }
    }

    static int findListItem(ListView list, FxCells cells, String value) {
        long end = System.nanoTime() + SEARCH_MS * 1000000;
        for (int i = 0; i < rows(list); i++) {
            if (System.nanoTime() < end && matches(cells.list(list, i).text, value)
                    || isValue(list.getItems().get(i), value)) {
                return i;
            }
        }
        throw new IllegalArgumentException("No list item " + Text.quote(value) + "; read_items lists the items");
    }

    // ---------------------------------------------------------------- bringing it into view

    /** The spot of a row (of a table: of its cell in column), after scrolling there if a user could not see it. */
    static Pointer.Spot bring(Control control, int row, int column, String what) {
        Pointer.Spot spot = shown(control, row, column, what);
        if (spot == null) {
            String failed = scrollTo(control, row, column);
            spot = shown(control, row, column, what);
            if (failed == null || spot != null) {
                failures = 0;
            } else if (++failures >= MAX_FAILURES) {
                failures = 0;
                throw new IllegalArgumentException(FxSteps.describe(control) + what
                        + " cannot be scrolled into view: the application's cells failed: " + failed);
            }
            if (spot == null) {
                throw new NotReady(FxSteps.describe(control) + what + " cannot be scrolled into view");
            }
        }
        if (spot.node.isDisabled()) {
            throw new NotReady(FxSteps.describe(control) + what + " is disabled");
        }
        return spot;
    }

    private static Pointer.Spot shown(Control control, int row, int column, String what) {
        FxCells cells = new FxCells();
        try {
            Node cell = column < 0 ? cells.onScreen(control).get(row)
                    : cells.cellAt(control, row, columns(control).get(column));
            if (cell == null) {
                return null;
            }
            Point2D point = aim((IndexedCell) cell);
            // in view as far as the control goes; what contains the control is scrolled by the mouse
            Point2D at = control.sceneToLocal(cell.localToScene(point, true), true);
            return at == null || !control.contains(at) || isCutOffInside(cell, point, control) ? null
                    : new Pointer.Spot(cell, point, what, row, column);
        } finally {
            cells.close();
        }
    }

    private static boolean isCutOffInside(Node cell, Point2D point, Control control) {
        Point2D at = cell.localToScene(point, true);
        for (Node in = cell.getParent(); in != null && in != control; in = in.getParent()) {
            Node clip = in.getClip();
            if (clip != null && !clip.contains(clip.parentToLocal(in.sceneToLocal(at, true)))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The text of a cell, near its start; else the control it shows; else near the start of the cell. Of several
     * controls none is meant by the cell as a whole: they have refs of their own.
     */
    private static Point2D aim(IndexedCell<?> cell) {
        Bounds box = cell.getLayoutBounds();
        Node graphic = cell.getGraphic();
        for (Object child : cell.getChildrenUnmodifiable()) {
            if (child instanceof javafx.scene.text.Text && child != graphic && ((Node) child).isVisible()
                    && !Text.isBlank(((javafx.scene.text.Text) child).getText())) {
                box = ((Node) child).getBoundsInParent();
                graphic = null;
            }
        }
        if (graphic != null && graphic.isVisible() && graphic.getParent() != null) {
            box = cell.sceneToLocal(graphic.localToScene(graphic.getLayoutBounds()));
            if (graphic instanceof Control) {
                return new Point2D((box.getMinX() + box.getMaxX()) / 2, (box.getMinY() + box.getMaxY()) / 2);
            }
            List<Node> texts = new ArrayList<Node>();
            List<Node> controls = new ArrayList<Node>();
            parts(graphic, graphic, texts, controls, 0);
            if (!texts.isEmpty()) {
                box = cell.sceneToLocal(texts.get(0).localToScene(texts.get(0).getLayoutBounds()));
            } else if (controls.size() == 1) {
                box = cell.sceneToLocal(controls.get(0).localToScene(controls.get(0).getLayoutBounds()));
                return new Point2D((box.getMinX() + box.getMaxX()) / 2, (box.getMinY() + box.getMaxY()) / 2);
            } else if (!controls.isEmpty()) {
                box = cell.getLayoutBounds();
                Pointer.Spot free = FxItemsSelect.beside(new Pointer.Spot(cell, new Point2D(box.getMinX()
                        + Math.min(box.getWidth() / 2, 20), (box.getMinY() + box.getMaxY()) / 2), ""));
                if (free == null) {
                    throw new IllegalArgumentException("This cell is filled by controls; use the ref that the "
                            + "snapshot gives for each of them below its row");
                }
                return free.point;
            }
        }
        return new Point2D(box.getMinX() + Math.min(box.getWidth() / 2, 20), (box.getMinY() + box.getMaxY()) / 2);
    }

    /** The texts and the controls inside what a cell shows; a handler on graphic itself is that of the whole cell. */
    static void parts(Node node, Node graphic, List<Node> texts, List<Node> controls, int depth) {
        if (!FxWindows.isVisible(node) || depth > 20) {
            return;
        }
        if (Pointer.takesClicks(node) && (node instanceof Control || node != graphic)) {
            controls.add(node);
        } else if (node instanceof Label || node instanceof javafx.scene.text.Text) {
            if (FxText.inside(node).length() > 0) {
                texts.add(node);
            }
        } else {
            for (Node child : FxTree.children(node)) {
                parts(child, graphic, texts, controls, depth + 1);
            }
        }
    }

    /** Scrolls to a row, and to a column unless it is -1. Returns what the application's cells threw meanwhile, or null. */
    static String scrollTo(Control control, int row, int column) {
        try {
            if (control instanceof TableView) {
                TableView table = (TableView) control;
                table.scrollTo(row);
                if (column >= 0) {
                    table.scrollToColumn((TableColumn) columns(control).get(column));
                }
            } else if (control instanceof TreeTableView) {
                TreeTableView table = (TreeTableView) control;
                table.scrollTo(row);
                if (column >= 0) {
                    table.scrollToColumn((TreeTableColumn) columns(control).get(column));
                }
            } else if (control instanceof ListView) {
                ((ListView) control).scrollTo(row);
            } else {
                ((TreeView) control).scrollTo(row);
            }
            control.applyCss();
            control.layout();
            return null;
        } catch (RuntimeException e) {
            return String.valueOf(e);
        }
    }

    private static Pointer.Spot header(Control table, int index) {
        List<TableColumnBase> columns = columns(table);
        Args.checkIndex(index, columns.size(), "col");
        TableColumnBase column = columns.get(index);
        Node header = findHeader(table, column, 0);
        String what = " column " + index + " " + Text.quote(FxText.of(column), 60);
        if (header == null || !FxWindows.isShown(header)) {
            throw new NotReady("The header of " + FxSteps.describe(table) + what + " is not visible");
        }
        Bounds box = header.getLayoutBounds();
        Point2D point = new Point2D(box.getMinX() + Math.min(box.getWidth() / 2, 20),
                (box.getMinY() + box.getMaxY()) / 2);
        if (isCutOffInside(header, point, table)) {
            if (table instanceof TableView) {
                ((TableView) table).scrollToColumn((TableColumn) column);
            } else {
                ((TreeTableView) table).scrollToColumn((TreeTableColumn) column);
            }
            table.layout();
        }
        return new Pointer.Spot(header, point, what, -1, index);
    }

    private static Node findHeader(Parent in, TableColumnBase column, int depth) {
        for (Node child : in.getChildrenUnmodifiable()) {
            if (FxInternals.columnOf(child) == column) {
                return child;
            }
            if (child instanceof Parent && !(child instanceof IndexedCell) && depth < 20) {
                Node found = findHeader((Parent) child, column, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
