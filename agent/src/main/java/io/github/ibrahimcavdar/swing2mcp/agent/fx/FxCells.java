package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.RefRegistry;

import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Cell;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TablePositionBase;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.util.Callback;
import javafx.util.StringConverter;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.WeakHashMap;

/**
 * What the cells of lists, tables and trees show, without scrolling, loading or expanding anything. One
 * object per request, on the JavaFX thread, {@link #close closed} at its end.
 *
 * <p>JavaFX has cells only for the rows on screen. The text of another row comes from a cell of our own, made
 * by the application's cell factory and shown nowhere; there is one per column and request, and it lets go of
 * the application's model when it is closed. While a cell is being edited, a second one at the same place
 * would end the edit, so ours then gets the item but no place. Where the factory's code fails, the value
 * itself is the text, and {@link Shown#toString()} says so.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
final class FxCells {

    static final String VALUE_ONLY = " (value, not the text shown)";

    /** The text of one cell. */
    static final class Shown {
        final String text;
        /** Whether text is only the value, because what the cell shows could not be found out. */
        final boolean valueOnly;

        Shown(String text, boolean valueOnly) {
            this.text = text;
            this.valueOnly = valueOnly;
        }

        /** The text, shortened to max characters, with the note that it is not what is shown if so. */
        String toString(int max) {
            return (text.length() > max ? text.substring(0, max) + "…" : text)
                    + (valueOnly ? VALUE_ONLY : "");
        }

        @Override
        public String toString() {
            return toString(Integer.MAX_VALUE);
        }
    }

    /** A cell that no request uses now, and the factory that made it. */
    private static final class Spare {
        final WeakReference<Object> factory;
        final WeakReference<IndexedCell> cell;

        Spare(Object factory, IndexedCell cell) {
            this.factory = new WeakReference<Object>(factory);
            this.cell = new WeakReference<IndexedCell>(cell);
        }
    }

    /**
     * By control or column. The cells of an application may listen to something that lives as long as it does and
     * so never go; such a cell is used again instead of adding one with every request.
     */
    private static final Map<Object, List<Spare>> SPARE = new WeakHashMap<Object, List<Spare>>();

    /** The parts of cells that have a ref, with the item and index of their row when they got it. */
    private static final Map<Node, Object[]> PARTS = new WeakHashMap<Node, Object[]>();

    /** Controls and columns with the cell made for them, or null where the factory failed to make one. */
    private final Map<Object, IndexedCell> own = new IdentityHashMap<Object, IndexedCell>();
    private final Map<Control, Map<Integer, IndexedCell>> onScreen =
            new IdentityHashMap<Control, Map<Integer, IndexedCell>>();

    // ---------------------------------------------------------------- what is on screen

    /** The cells (of a table: the rows) that show the entries of a control now, by index, partly visible ones too. */
    Map<Integer, IndexedCell> onScreen(Control control) {
        Map<Integer, IndexedCell> cells = onScreen.get(control);
        if (cells == null) {
            cells = new TreeMap<Integer, IndexedCell>();
            if (control.getScene() != null) {
                collect(control, control, cells, 0);
            }
            onScreen.put(control, cells);
        }
        return cells;
    }

    private static void collect(Parent in, Control control, Map<Integer, IndexedCell> cells, int depth) {
        for (Node child : in.getChildrenUnmodifiable()) {
            if (!child.isVisible()) {
                continue; // a spare cell keeps its old text
            }
            if (child instanceof IndexedCell) {
                IndexedCell cell = (IndexedCell) child;
                if (cell.getIndex() >= 0 && !cell.isEmpty() && isInView(cell, control)) {
                    cells.put(cell.getIndex(), cell);
                }
            } else if (child instanceof Parent && depth < 20) {
                collect((Parent) child, control, cells, depth + 1);
            }
        }
    }

    /** Whether any of a cell shows between the edges that cut the rows off. */
    private static boolean isInView(Node cell, Control control) {
        javafx.geometry.Bounds bounds = cell.localToScene(cell.getLayoutBounds());
        Node at = cell.getParent();
        for (int i = 0; i < 20 && at != null && at != control.getParent(); i++) {
            if (at.getClip() != null || at == control) {
                javafx.geometry.Bounds edge = at == control || at.getClip() == null
                        ? at.localToScene(at.getLayoutBounds())
                        : at.localToScene(at.getClip().getBoundsInParent());
                // a pixel is not worth a row
                if (bounds.getMaxY() <= edge.getMinY() + 1 || bounds.getMinY() >= edge.getMaxY() - 1) {
                    return false;
                }
            }
            at = at.getParent();
        }
        return true;
    }

    /** The first row of a control that is in view; 0 if it has not been laid out yet. */
    int firstVisible(Control control) {
        Map<Integer, IndexedCell> cells = onScreen(control);
        return cells.isEmpty() ? 0 : cells.keySet().iterator().next();
    }

    /** The cell of a table row that is on screen, or null; also null for a column scrolled out sideways. */
    IndexedCell cellAt(Control table, int row, TableColumnBase column) {
        IndexedCell inRow = onScreen(table).get(row);
        if (inRow != null) {
            for (Object child : inRow.getChildrenUnmodifiable()) {
                if (child instanceof TableCell && ((TableCell) child).getTableColumn() == column
                        || child instanceof TreeTableCell && ((TreeTableCell) child).getTableColumn() == column) {
                    return (IndexedCell) child;
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- text

    Shown table(TableView table, final int row, final TableColumn column) {
        Object item = table.getItems().get(row);
        IndexedCell inRow = onScreen(table).get(row);
        IndexedCell shown = inRow == null || inRow.getItem() != item ? null : cellAt(table, row, column);
        if (shown != null && !shown.isEditing() && !shown.isEmpty()) {
            return new Shown(textOf(shown), false);
        }
        try {
            TableCell cell = (TableCell) own.get(column);
            if (cell == null) {
                failIfTried(column);
                cell = (TableCell) spare(column);
                cell = cell != null ? cell : (TableCell) column.getCellFactory().call(column);
                own.put(column, cell);
                TableRow of = (TableRow) own.get(table);
                if (of == null) {
                    of = new TableRow();
                    of.updateTableView(table);
                    own.put(table, of);
                }
                cell.updateTableRow(of);
                cell.updateTableView(table);
                cell.updateTableColumn(column);
            }
            boolean edited = isEdited(table.getEditingCell(), row, column);
            place(own.get(table), cell, isEdited(table.getEditingCell(), row, null) ? -1 : row, edited ? -1 : row);
            if (edited) {
                FxInternals.updateItem(cell, column.getCellData(row));
            }
            return new Shown(textOf(cell), false);
        } catch (Throwable e) {
            return failed(e, column, new ValueOf() {
                Object value() {
                    return column.getCellData(row);
                }
            });
        }
    }

    /**
     * Moves a cell of a table to a row. When it is emptied its row is empty before it, as JavaFX does it: an
     * application's cell may write what it shows then into the item of its row.
     */
    private static void place(IndexedCell inRow, IndexedCell cell, int row, int index) {
        if (index < 0) {
            inRow.updateIndex(-1);
            cell.updateIndex(-1);
        }
        inRow.updateIndex(row);
        if (index >= 0) {
            cell.updateIndex(index);
        }
    }

    Shown treeTable(TreeTableView table, final int row, final TreeTableColumn column) {
        TreeItem item = table.getTreeItem(row);
        IndexedCell inRow = onScreen(table).get(row);
        IndexedCell shown = inRow == null || ((TreeTableRow) inRow).getTreeItem() != item ? null
                : cellAt(table, row, column);
        if (shown != null && !shown.isEditing() && !shown.isEmpty()) {
            return new Shown(textOf(shown), false);
        }
        try {
            TreeTableCell cell = (TreeTableCell) own.get(column);
            if (cell == null) {
                failIfTried(column);
                cell = (TreeTableCell) spare(column);
                cell = cell != null ? cell : (TreeTableCell) column.getCellFactory().call(column);
                own.put(column, cell);
                TreeTableRow of = (TreeTableRow) own.get(table);
                if (of == null) {
                    of = new TreeTableRow();
                    of.updateTreeTableView(table);
                    own.put(table, of);
                }
                cell.updateTreeTableRow(of);
                cell.updateTreeTableView(table);
                cell.updateTreeTableColumn(column);
            }
            boolean edited = isEdited(table.getEditingCell(), row, column);
            place(own.get(table), cell, isEdited(table.getEditingCell(), row, null) ? -1 : row, edited ? -1 : row);
            if (edited) {
                FxInternals.updateItem(cell, column.getCellData(row));
            }
            return new Shown(textOf(cell), false);
        } catch (Throwable e) {
            return failed(e, column, new ValueOf() {
                Object value() {
                    return column.getCellData(row);
                }
            });
        }
    }

    Shown list(ListView list, final int index) {
        final Object item = list.getItems().get(index);
        IndexedCell shown = onScreen(list).get(index);
        if (shown != null && shown.getItem() == item && !shown.isEditing()) {
            return new Shown(textOf(shown), false);
        }
        try {
            ListCell cell = (ListCell) own.get(list);
            if (cell == null) {
                failIfTried(list);
                cell = (ListCell) spare(list);
                cell = cell != null ? cell : list.getCellFactory() == null ? plainListCell()
                        : (ListCell) list.getCellFactory().call(list);
                own.put(list, cell);
                cell.updateListView(list);
            }
            if (list.getEditingIndex() == index) {
                cell.updateIndex(-1);
                FxInternals.updateItem(cell, item);
            } else {
                cell.updateIndex(index);
            }
            return new Shown(textOf(cell), false);
        } catch (Throwable e) {
            return failed(e, list, new ValueOf() {
                Object value() {
                    return item;
                }
            });
        }
    }

    /** A node of a tree, also one inside a collapsed node; the row of that one is -1. */
    Shown tree(TreeView tree, final TreeItem item, int row) {
        IndexedCell shown = row < 0 ? null : onScreen(tree).get(row);
        if (shown instanceof TreeCell && ((TreeCell) shown).getTreeItem() == item && !shown.isEditing()) {
            return new Shown(textOf(shown), false);
        }
        try {
            TreeCell cell = (TreeCell) own.get(tree);
            if (cell == null) {
                failIfTried(tree);
                cell = (TreeCell) spare(tree);
                cell = cell != null ? cell : tree.getCellFactory() == null ? plainTreeCell()
                        : (TreeCell) tree.getCellFactory().call(tree);
                own.put(tree, cell);
                cell.updateTreeView(tree);
            }
            if (row < 0 || tree.getEditingItem() == item) {
                cell.updateIndex(-1);
                cell.updateTreeItem(item);
                FxInternals.updateItem(cell, item.getValue());
            } else {
                cell.updateIndex(row);
            }
            return new Shown(textOf(cell), false);
        } catch (Throwable e) {
            return failed(e, tree, new ValueOf() {
                Object value() {
                    return item.getValue();
                }
            });
        }
    }

    /** A value of a combo box as its list shows it; "" for no value. */
    Shown combo(final ComboBox combo, final Object value) {
        if (value == null) {
            return new Shown("", false);
        }
        if (combo.getCellFactory() == null) {
            return converted(combo.getConverter(), value);
        }
        try {
            ListCell cell = optionCell(combo, value);
            String text = textOf(cell);
            return text.length() > 0 ? new Shown(text, false) : converted(combo.getConverter(), value);
        } catch (Throwable e) {
            return failed(e, combo, new ValueOf() {
                Object value() {
                    return value;
                }
            });
        }
    }

    /** Whether the application's cells show an item of a combo box as one that cannot be picked. */
    boolean isDisabled(ComboBox combo, Object item) {
        if (combo.getCellFactory() == null || item == null) {
            return false;
        }
        try {
            return optionCell(combo, item).isDisable();
        } catch (RuntimeException e) {
            return false; // what its cells look like cannot be found out
        }
    }

    private ListCell optionCell(ComboBox combo, Object value) {
        ListCell cell = (ListCell) own.get(combo);
        if (cell == null) {
            failIfTried(combo);
            // an empty list: a factory may look at it, and the combo box's own items must not get listeners
            ListView list = new ListView(FXCollections.observableArrayList());
            cell = (ListCell) spare(combo);
            cell = cell != null ? cell : (ListCell) ((Callback) combo.getCellFactory()).call(list);
            own.put(combo, cell);
            cell.updateListView(list);
        }
        FxInternals.updateItem(cell, value);
        return cell;
    }

    /**
     * What a combo box that cannot be edited shows while its list is closed. That is not always the text of
     * the same value in the list: its cell factory makes the cells of the list only.
     */
    static Shown comboValue(ComboBox combo) {
        Object value = combo.getValue();
        if (value == null) {
            return new Shown("", false);
        }
        ListCell cell = combo.getButtonCell();
        String text = cell == null || cell.isEmpty() ? "" : textOf(cell);
        return text.length() > 0 ? new Shown(text, false) : converted(combo.getConverter(), value);
    }

    static Shown choice(ChoiceBox box, Object value) {
        return value == null ? new Shown("", false) : converted(box.getConverter(), value);
    }

    private static Shown converted(StringConverter converter, Object value) {
        try {
            String text = converter == null ? String.valueOf(value) : converter.toString(value);
            return new Shown(FxText.plain(FxText.oneLine(text)), false);
        } catch (RuntimeException e) {
            return new Shown(FxText.oneLine(FxText.valueOf(value)), true);
        }
    }

    /** What a cell shows: its text, or else what its graphic says. */
    static String textOf(Cell cell) {
        String text = FxText.plain(FxText.oneLine(cell.getText()));
        Node graphic = cell.getGraphic();
        if (graphic instanceof CheckBox && text.length() == 0) {
            return FxText.inside(graphic);
        }
        return graphic != null && (text.length() == 0 || cell.getContentDisplay() == ContentDisplay.GRAPHIC_ONLY)
                ? FxText.inside(graphic) : text;
    }

    // ---------------------------------------------------------------- failing factories

    private abstract static class ValueOf {
        abstract Object value() throws Exception;
    }

    private Shown failed(Throwable error, Object maker, ValueOf of) {
        if (error instanceof VirtualMachineError && !(error instanceof StackOverflowError)) {
            throw (VirtualMachineError) error;
        }
        if (!own.containsKey(maker)) {
            own.put(maker, null); // the factory made nothing: it is not asked again for every row
        }
        try {
            Object value = of.value();
            return new Shown(value == null ? "" : FxText.oneLine(FxText.valueOf(value)), true);
        } catch (Exception e) {
            return new Shown("(cannot be read: " + e.getClass().getSimpleName() + ")", false);
        }
    }

    private void failIfTried(Object maker) {
        if (own.containsKey(maker)) {
            throw new IllegalStateException("the cell factory failed");
        }
    }

    /** Whether a cell is being edited; with column null: the row as a whole. */
    private static boolean isEdited(TablePositionBase editing, int row, TableColumnBase column) {
        return editing != null && editing.getRow() == row && editing.getTableColumn() == column;
    }

    /** What JavaFX itself uses without a cell factory. */
    private static ListCell plainListCell() {
        return new ListCell() {
            @Override
            protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item instanceof Node ? FxText.inside((Node) item)
                        : item.toString());
            }
        };
    }

    private static TreeCell plainTreeCell() {
        return new TreeCell() {
            @Override
            protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item instanceof Node ? FxText.inside((Node) item)
                        : item.toString());
            }
        };
    }

    // ---------------------------------------------------------------- cells used again

    private static Object factoryOf(Object maker) {
        return maker instanceof TableColumn ? ((TableColumn) maker).getCellFactory()
                : maker instanceof TreeTableColumn ? ((TreeTableColumn) maker).getCellFactory()
                : maker instanceof ListView ? ((ListView) maker).getCellFactory()
                : maker instanceof TreeView ? ((TreeView) maker).getCellFactory()
                : maker instanceof ComboBox ? ((ComboBox) maker).getCellFactory() : null;
    }

    /** A cell of an earlier request that the present factory of a control or column has made, or null. */
    static IndexedCell spare(Object maker) {
        List<Spare> spares = SPARE.get(maker);
        while (spares != null && !spares.isEmpty()) {
            Spare spare = spares.remove(spares.size() - 1);
            IndexedCell cell = spare.cell.get();
            if (cell != null && spare.factory.get() == factoryOf(maker)) {
                return cell;
            }
        }
        return null;
    }

    /** Keeps an empty cell for the next request. */
    static void keep(Object maker, IndexedCell cell) {
        Object factory = factoryOf(maker);
        if (factory != null) {
            List<Spare> spares = SPARE.get(maker);
            if (spares == null) {
                spares = new ArrayList<Spare>();
                SPARE.put(maker, spares);
            }
            spares.add(new Spare(factory, cell));
        }
    }

    /** The classes of cells have new code: those made before are of no use. */
    static void forgetSpares() {
        SPARE.clear();
    }

    /** Lets go of everything our own cells listen to. */
    void close() {
        Set<IndexedCell> emptied = Collections.newSetFromMap(new IdentityHashMap<IndexedCell, Boolean>());
        for (int pass = 0; pass < 2; pass++) { // rows first, see place()
            for (IndexedCell cell : own.values()) {
                if (cell != null && (cell instanceof TableRow || cell instanceof TreeTableRow) == (pass == 0)) {
                    try {
                        cell.updateIndex(-1);
                        if (!cell.isEmpty()) {
                            FxInternals.empty(cell); // it had an item without a place
                        }
                        emptied.add(cell);
                    } catch (RuntimeException e) {
                        // the application's updateItem failed on "empty"; the rest is still to be let go
                    }
                }
            }
        }
        for (Map.Entry<Object, IndexedCell> made : own.entrySet()) {
            IndexedCell cell = made.getValue();
            if (cell == null) {
                continue;
            }
            try {
                if (cell instanceof TableCell) {
                    ((TableCell) cell).updateTableView(null);
                } else if (cell instanceof TableRow) {
                    ((TableRow) cell).updateTableView(null);
                } else if (cell instanceof TreeTableCell) {
                    ((TreeTableCell) cell).updateTreeTableView(null);
                } else if (cell instanceof TreeTableRow) {
                    ((TreeTableRow) cell).updateTreeTableView(null);
                } else if (cell instanceof ListCell) {
                    ((ListCell) cell).updateListView(null);
                } else if (cell instanceof TreeCell) {
                    ((TreeCell) cell).updateTreeView(null);
                }
                if (emptied.contains(cell)) {
                    keep(made.getKey(), cell);
                }
            } catch (RuntimeException e) {
                // its listeners are weak: they go with the cell
            }
        }
        own.clear();
        onScreen.clear();
    }

    // ---------------------------------------------------------------- controls inside cells

    /** The cell of the list, tree or (whole) table row that a node is in, or null. */
    private static IndexedCell rowOf(Node node) {
        Node at = node.getParent();
        while (at != null && (!(at instanceof IndexedCell) || at instanceof TableCell || at instanceof TreeTableCell)) {
            at = at.getParent();
        }
        return (IndexedCell) at;
    }

    /**
     * Before a part of a cell gets its ref: one that was given while the cell showed another row must not lead
     * to this one.
     */
    static void claim(Node part, RefRegistry refs) {
        if (isInOtherRow(part)) {
            refs.forget(part);
        }
        IndexedCell row = rowOf(part);
        if (row != null) {
            PARTS.put(part, new Object[]{new WeakReference<Object>(row.getItem()), row.getIndex()});
        }
    }

    /** Whether a part of a cell got its ref while the cell, which JavaFX uses for any row, showed another one. */
    static boolean isInOtherRow(Node node) {
        Object[] then = PARTS.get(node);
        IndexedCell row = then == null ? null : rowOf(node);
        return row != null && (row.getItem() != ((WeakReference<?>) then[0]).get()
                || row.getIndex() != (Integer) then[1]);
    }
}
