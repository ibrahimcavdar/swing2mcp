package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.NotReady;

import javafx.collections.ObservableList;
import javafx.scene.control.Control;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The nodes of a TreeView, or of a TreeTableView, for one request: which are visible rows, what they show, and
 * their paths. On the JavaFX thread, {@link #close closed} at its end.
 *
 * <p>Applications make a node load its children by overriding {@code getChildren}, so even counting them loads
 * them. A closed node of such a class is therefore not asked: {@link #children} is null.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
final class FxItemsTree {

    private static final int MAX_DEPTH = 500;

    private final Control control;
    private final FxCells cells;
    /** The visible rows from top to bottom, collected in one pass: JavaFX counts from the top for each one. */
    private List<TreeItem> rows;
    private Map<TreeItem, Integer> places;
    /** For nodes of a table that have no row; by column. */
    private final Map<TreeTableColumn, TreeTableCell> own = new IdentityHashMap<TreeTableColumn, TreeTableCell>();
    private TreeTableRow ownRow;

    FxItemsTree(Control control, FxCells cells) {
        this.control = control;
        this.cells = cells;
    }

    static boolean isTree(Object element) {
        return element instanceof TreeView || element instanceof TreeTableView;
    }

    TreeItem root() {
        return control instanceof TreeView ? ((TreeView) control).getRoot() : ((TreeTableView) control).getRoot();
    }

    private boolean showsRoot() {
        return control instanceof TreeView ? ((TreeView) control).isShowRoot()
                : ((TreeTableView) control).isShowRoot();
    }

    // ---------------------------------------------------------------- rows

    List<TreeItem> rows() {
        if (rows == null) {
            rows = new ArrayList<TreeItem>();
            places = new IdentityHashMap<TreeItem, Integer>();
            TreeItem root = root();
            if (root != null) {
                if (showsRoot()) {
                    add(root);
                }
                Deque<Iterator<TreeItem>> open = new ArrayDeque<Iterator<TreeItem>>();
                open.push(shownChildren(root));
                while (!open.isEmpty()) {
                    if (!open.peek().hasNext()) {
                        open.pop();
                        continue;
                    }
                    TreeItem item = open.peek().next();
                    if (item != null) {
                        add(item);
                        open.push(shownChildren(item));
                    }
                }
            }
        }
        return rows;
    }

    private void add(TreeItem item) {
        places.put(item, rows.size());
        rows.add(item);
    }

    private static Iterator<TreeItem> shownChildren(TreeItem item) {
        return item.isExpanded() && !item.isLeaf() ? new ArrayList<TreeItem>(item.getChildren()).iterator()
                : Collections.<TreeItem>emptyList().iterator();
    }

    /** The visible row of a node, or -1 inside a closed one. */
    int row(TreeItem item) {
        rows();
        Integer row = places.get(item);
        return row == null ? -1 : row;
    }

    /** 0 for the root, also if it is hidden. */
    int level(TreeItem item) {
        int level = 0;
        for (TreeItem at = item.getParent(); at != null && level < MAX_DEPTH; at = at.getParent()) {
            level++;
        }
        return level;
    }

    /** The children of a node, or null if asking for them might load them. */
    List<TreeItem> children(TreeItem item) {
        if (item.isLeaf()) {
            return Collections.emptyList();
        }
        if ((!item.isExpanded() || row(item) < 0 && item != root()) && loadsChildren(item)) {
            return null;
        }
        return new ArrayList<TreeItem>(item.getChildren());
    }

    private static boolean loadsChildren(TreeItem item) {
        if (FxNaming.isPlatformClass(item.getClass())) {
            return false;
        }
        for (Class<?> c = item.getClass(); c != null && !FxNaming.isPlatformClass(c); c = c.getSuperclass()) {
            for (java.lang.reflect.Method method : c.getDeclaredMethods()) {
                if (method.getName().equals("getChildren") && method.getParameterTypes().length == 0
                        && ObservableList.class.isAssignableFrom(method.getReturnType())) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- texts and paths

    FxCells.Shown text(TreeItem item) {
        if (control instanceof TreeView) {
            return cells.tree((TreeView) control, item, row(item));
        }
        TreeTableColumn column = treeColumn();
        return column == null ? new FxCells.Shown(FxText.oneLine(FxText.valueOf(item.getValue())), true)
                : text(item, column);
    }

    /** The column with the arrows, whose texts make the paths; null if no column is shown. */
    private TreeTableColumn treeColumn() {
        TreeTableView table = (TreeTableView) control;
        List<TreeTableColumn> shown = table.getVisibleLeafColumns();
        return shown.contains(table.getTreeColumn()) ? table.getTreeColumn() : shown.isEmpty() ? null : shown.get(0);
    }

    /** What a column of a table shows for a node; for one inside a closed node, what it would show. */
    FxCells.Shown text(TreeItem item, final TreeTableColumn column) {
        TreeTableView table = (TreeTableView) control;
        int row = row(item);
        if (row >= 0) {
            return cells.treeTable(table, row, column);
        }
        Object value;
        try {
            value = column.getCellData((Object) item);
        } catch (RuntimeException e) {
            return new FxCells.Shown("(cannot be read: " + e.getClass().getSimpleName() + ")", false);
        }
        if (value instanceof Boolean) {
            // a check box cell finds its value by the row, which there is none of
            return new FxCells.Shown((Boolean) value ? "[x]" : "[ ]", false);
        }
        try {
            if (ownRow == null) {
                ownRow = new TreeTableRow();
                ownRow.updateTreeTableView(table);
            }
            ownRow.updateTreeItem(item);
            FxInternals.updateItem(ownRow, item.getValue());
            TreeTableCell cell = own.get(column);
            if (cell == null) {
                cell = (TreeTableCell) FxCells.spare(column);
                cell = cell != null ? cell : (TreeTableCell) column.getCellFactory().call(column);
                own.put(column, cell);
                cell.updateTreeTableRow(ownRow);
                cell.updateTreeTableView(table);
                cell.updateTreeTableColumn(column);
            }
            FxInternals.updateItem(cell, value);
            return new FxCells.Shown(FxCells.textOf(cell), false);
        } catch (RuntimeException e) {
            return new FxCells.Shown(value == null ? "" : FxText.oneLine(FxText.valueOf(value)), true);
        }
    }

    /** "Root/Child" as select and expand take it (a hidden root left out). */
    String path(TreeItem item) {
        String path = "";
        TreeItem at = item;
        for (int i = 0; i < MAX_DEPTH && at != null && (at != root() || showsRoot()); i++) {
            String text = text(at).text;
            path = path.length() == 0 ? text : text + "/" + path;
            at = at.getParent();
        }
        return path;
    }

    // ---------------------------------------------------------------- finding a node

    /** Splits "Root/Child/Leaf" or "Root > Child > Leaf" into node texts. */
    static List<String> parts(String path) {
        List<String> parts = new ArrayList<String>();
        for (String part : path.contains(" > ") ? path.split(" > ") : path.split("/")) {
            if (part.trim().length() > 0) {
                parts.add(part.trim());
            }
        }
        return parts;
    }

    boolean shows(TreeItem item, String wanted) {
        if (FxItems.matches(text(item).text, wanted) || FxItems.isValue(item.getValue(), wanted)) {
            return true;
        }
        TreeTableColumn column = control instanceof TreeTableView ? treeColumn() : null;
        try {
            return column != null && FxItems.isValue(column.getCellData((Object) item), wanted);
        } catch (RuntimeException e) {
            return false; // the application's value factory fails for this node
        }
    }

    /**
     * The node at a path of node texts; the root may be left out. With expand, every ancestor is expanded on
     * the way, as a user would do, so trees that load children on expansion work. A missing child is "not
     * ready yet" (children may load in the background).
     */
    TreeItem find(String path, boolean expand) {
        TreeItem node = root();
        if (node == null) {
            throw new IllegalArgumentException("The tree is empty");
        }
        List<String> parts = parts(path);
        int start = parts.size() > 0 && shows(node, parts.get(0)) ? 1 : 0;
        for (int p = start; p < parts.size(); p++) {
            if (expand && !node.isExpanded() && !node.isLeaf()) {
                node.setExpanded(true);
                rows = null;
            }
            String above = above(parts, p);
            List<TreeItem> children = expand ? new ArrayList<TreeItem>(node.getChildren()) : children(node);
            if (children == null) {
                throw new IllegalArgumentException("The children of " + Text.quote(above)
                        + " are not loaded yet; expand_node loads them");
            }
            TreeItem match = null;
            List<String> names = new ArrayList<String>();
            for (TreeItem child : children) {
                if (shows(child, parts.get(p))) {
                    match = child;
                    break;
                }
                if (names.size() < 20) {
                    names.add(text(child).text);
                }
            }
            if (match == null) {
                throw new NotReady("No node " + Text.quote(parts.get(p)) + " "
                        + (p == 0 ? "at the top of the tree" : "under " + Text.quote(above))
                        + "; there are " + (names.isEmpty() ? "no nodes" : names.toString()));
            }
            node = match;
        }
        return node;
    }

    /** Whether a text can only be meant as a path here: it has parts, and the first is the root or right under it. */
    boolean isPath(String value) {
        List<String> parts = parts(value);
        TreeItem root = root();
        if (root == null || parts.size() < 2) {
            return false;
        }
        boolean found = shows(root, parts.get(0));
        List<TreeItem> children = children(root);
        for (int i = 0; !found && children != null && i < children.size(); i++) {
            found = shows(children.get(i), parts.get(0));
        }
        return found;
    }

    private static String above(List<String> parts, int count) {
        StringBuilder sb = new StringBuilder();
        for (String part : parts.subList(0, count)) {
            sb.append(sb.length() > 0 ? "/" : "").append(part);
        }
        return sb.toString();
    }

    /** The visible row of a node that {@link #find} has made visible; an error if the application closed it again. */
    int shownRow(TreeItem item) {
        int row = row(item);
        if (row < 0 && item == root()) {
            throw new IllegalArgumentException("The root of this tree is hidden");
        }
        if (row < 0) {
            String closed = closedAbove(item);
            throw new IllegalArgumentException(closed != null ? closed : "Node "
                    + Text.quote(text(item).toString(60)) + " is not visible: it is no longer in the tree");
        }
        return row;
    }

    /** Why a node has no row although {@link #find} opened everything above it; null if nothing above is closed. */
    String closedAbove(TreeItem item) {
        TreeItem closed = item.getParent();
        for (int i = 0; i < MAX_DEPTH && closed != null && closed.isExpanded(); i++) {
            closed = closed.getParent();
        }
        return closed == null ? null : "Node " + Text.quote(text(item).toString(60))
                + " is not visible: the application did not let " + Text.quote(path(closed)) + " expand";
    }

    /** Lets go of everything our own cells listen to. */
    void close() {
        if (ownRow != null) { // before its cells, as in FxCells
            FxInternals.empty(ownRow);
            ownRow.updateTreeItem(null);
        }
        for (Map.Entry<TreeTableColumn, TreeTableCell> made : own.entrySet()) {
            try {
                FxInternals.empty(made.getValue());
                made.getValue().updateTreeTableView(null);
                FxCells.keep(made.getKey(), made.getValue());
            } catch (RuntimeException e) {
                // the application's updateItem failed on "empty"; its listeners are weak
            }
        }
        own.clear();
        if (ownRow != null) {
            ownRow.updateTreeTableView(null);
            ownRow = null;
        }
    }
}
