package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Args;
import io.github.ibrahimcavdar.swing2mcp.agent.Locators;
import io.github.ibrahimcavdar.swing2mcp.agent.Picks;
import io.github.ibrahimcavdar.swing2mcp.agent.Picks.Pick;
import io.github.ibrahimcavdar.swing2mcp.agent.Result;
import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.NotReady;
import io.github.ibrahimcavdar.swing2mcp.agent.Waiting.Stopped;

import javafx.event.ActionEvent;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.DateCell;
import javafx.scene.control.DatePicker;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ListView;
import javafx.scene.control.PopupControl;
import javafx.scene.control.SelectionModel;
import javafx.scene.control.Separator;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableSelectionModel;
import javafx.scene.control.TableView;
import javafx.scene.control.TitledPane;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.scene.input.MouseButton;
import javafx.scene.paint.Color;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * select_option and expand_node, with the words of the Swing adapter. One entry is selected directly, which
 * tells the application's listeners as a click would; several are clicked with Ctrl and Shift.
 *
 * <p>The list may change between finding an entry and selecting it, e.g. because the application filters it
 * when the first of several is selected. So an {@link Entry} remembers the item and not only its position.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
final class FxItemsSelect {

    /** Options listed in an error; Swing lists them all, but a JavaFX list may have any number. */
    private static final int MAX_LISTED = 100;
    /** How long to wait for the children of a node: with an entry that says so, and with one that may be a child. */
    private static final long LOADING_MS = 5000;
    private static final long MAYBE_LOADING_MS = 600;

    private final Locators locators;

    FxItemsSelect(Locators locators) {
        this.locators = locators;
    }

    // ---------------------------------------------------------------- one entry

    /** What to do to select one entry; made and used on the JavaFX thread. */
    private abstract static class Choice {
        /** For the result. */
        final String text;
        String in;

        Choice(String text) {
            this.text = text;
        }

        abstract void choose();

        /** The steps that select it. */
        List<Runnable> steps() {
            List<Runnable> steps = new ArrayList<Runnable>();
            steps.add(new Runnable() {
                public void run() {
                    choose();
                }
            });
            return steps;
        }

        /** Null if the entry is selected, else what is instead. */
        abstract String instead();
    }

    Result select(final Map<String, String> p) throws Exception {
        if (!Text.isBlank(p.get("values")) || !Text.isBlank(p.get("indexes")) || !Text.isBlank(p.get("to"))
                || "true".equalsIgnoreCase(p.get("add")) || "true".equalsIgnoreCase(p.get("deselect"))) {
            return selectMany(p);
        }
        final Object element = FxSteps.resolve(locators, p, "ref");
        final String value = p.get("value");
        final Integer index = Args.optInt(p, "index");
        if (value == null && index == null) {
            throw new IllegalArgumentException("select needs either value or index");
        }
        StringBuilder waited = new StringBuilder();
        final Choice choice = FxSteps.whenUsable(element instanceof Node ? (Node) element : null, p, waited,
                new Callable<Choice>() {
            public Choice call() {
                if (element instanceof Node) {
                    FxSteps.ensureUsableByKeys((Node) element);
                }
                Choice found = choice(element, value, index, p.get("col"));
                if (found != null) {
                    found.in = FxSteps.describe(element);
                }
                return found;
            }
        });
        if (choice == null) {
            return selectMany(p); // the open list of a combo box: a click takes the entry over and closes it
        }
        final String[] outcome = {""};
        List<Runnable> steps = choice.steps();
        steps.add(new Runnable() {
            public void run() {
                String instead = choice.instead();
                if (instead != null) {
                    outcome[0] = "\nThe application did not keep this selection. Now selected: " + instead + ".";
                }
            }
        });
        Result result = FxSteps.perform(waited + "Selected " + Text.quote(choice.text) + " in " + choice.in, steps, 0);
        return new Result(result.message + outcome[0], result.settled, result.failed);
    }

    private static Choice choice(Object element, String value, Integer index, String col) {
        if (element instanceof ComboBox || element instanceof ChoiceBox) {
            return option((Control) element, value, index);
        }
        if (element instanceof TabPane) {
            return tab((TabPane) element, value, index);
        }
        if (element instanceof DatePicker) {
            return date((DatePicker) element, value);
        }
        if (element instanceof ColorPicker) {
            return color((ColorPicker) element, value);
        }
        if (FxItems.isVirtual(element)) {
            return isListOfCombo(element) ? null : entry((Control) element, value, index, col);
        }
        throw new IllegalArgumentException(FxSteps.describe(element) + " does not support select; use click");
    }

    private static boolean isListOfCombo(Object element) {
        Window window = FxWindows.windowOf((Node) element);
        return window instanceof PopupControl && ((PopupControl) window).getStyleClass().contains("combo-box-popup");
    }

    private static void needModel(Control control) {
        if (FxItemsRead.model(control) == null) {
            throw new IllegalArgumentException(FxSteps.describe(control)
                    + " lets nothing be selected: the application took its selection model away");
        }
    }

    /** The position of value by the rules of all select_option targets, or index if it is in range. */
    private static int pick(List<String> texts, String value, Integer index) {
        try {
            return Args.pick(texts, value, index);
        } catch (IllegalArgumentException e) {
            if (index != null || texts.size() <= MAX_LISTED) {
                throw e;
            }
            throw new IllegalArgumentException("No option matching " + Text.quote(value) + "; options: "
                    + texts.subList(0, MAX_LISTED) + " and " + (texts.size() - MAX_LISTED)
                    + " more; read_items lists them");
        }
    }

    private static Choice option(final Control box, String value, Integer index) {
        needModel(box);
        final ComboBox combo = box instanceof ComboBox ? (ComboBox) box : null;
        final List<?> items = combo != null ? combo.getItems() : ((ChoiceBox) box).getItems();
        List<String> texts = new ArrayList<String>();
        FxCells cells = new FxCells();
        final int i;
        final Object item;
        try {
            long end = System.nanoTime() + FxItems.SEARCH_MS * 1000000;
            for (Object option : items == null ? Collections.emptyList() : items) {
                texts.add(option instanceof Separator ? "----"
                        : System.nanoTime() < end ? FxItemsRead.option(cells, box, option).text
                        : FxText.oneLine(FxText.valueOf(option))); // as in a very long list
            }
            i = pick(texts, value, index);
            item = items.get(i);
            if (item instanceof Separator) {
                throw new IllegalArgumentException("Option " + i + " is only a separator");
            }
            if (combo != null && cells.isDisabled(combo, item)) {
                throw new NotReady("Option " + Text.quote(texts.get(i)) + " of " + FxSteps.describe(box)
                        + " is disabled");
            }
        } finally {
            cells.close();
        }
        final boolean inCell = isInEditedCell(box);
        return new Choice(texts.get(i)) {
            private int at() {
                int at = again(combo != null ? combo.getItems() : ((ChoiceBox) box).getItems(), item, i);
                if (at < 0) {
                    throw gone(text);
                }
                return at;
            }

            /** A cell's combo box ends the edit when its list is clicked, not when its value changes. */
            @Override
            List<Runnable> steps() {
                if (!inCell || combo == null) {
                    return super.steps();
                }
                List<Runnable> steps = new ArrayList<Runnable>();
                steps.add(new Runnable() {
                    public void run() {
                        combo.show();
                    }
                });
                steps.addAll(Pointer.click(new Pointer.Aim() {
                    public Pointer.Spot spot() {
                        ListView list = listOf(combo);
                        Pointer.Spot spot = FxItems.bring(list, at(), -1, " item " + i + " " + Text.quote(text, 60));
                        Pointer.ensureReachable(spot.node, spot.point, list);
                        return spot;
                    }
                }, 1, MouseButton.PRIMARY, Keys.Modifiers.NONE));
                return steps;
            }

            void choose() {
                int at = at();
                if (inCell) {
                    ((ChoiceBox) box).show(); // a cell's choice box ends the edit when its list closes
                }
                FxItemsRead.model(box).select(at);
                // an open list closes after the pick, as it does when a user picks from it
                if (combo != null && combo.isShowing()) {
                    combo.hide();
                } else if (combo == null && ((ChoiceBox) box).isShowing()) {
                    ((ChoiceBox) box).hide();
                }
            }

            String instead() {
                Object now = combo != null ? combo.getValue() : ((ChoiceBox) box).getValue();
                return now == item || now != null && now.equals(item) ? null
                        : now == null ? "nothing" : Text.quote(FxItemsRead.value(box).toString());
            }
        };
    }

    static boolean isInEditedCell(Node node) {
        for (Node at = node.getParent(); at != null; at = at.getParent()) {
            if (at instanceof IndexedCell) {
                return ((IndexedCell) at).isEditing();
            }
        }
        return false;
    }

    /** The open list of a combo box, which JavaFX puts into a window of its own. */
    private static ListView listOf(ComboBox combo) {
        for (Window popup : FxWindows.popups(FxWindows.windowOf(combo))) {
            ListView list = popup.getScene() == null ? null : listIn(popup.getScene().getRoot(), 0);
            if (list != null && list.getItems() == combo.getItems() && isListOfCombo(list)) {
                return list;
            }
        }
        throw new NotReady("The list of " + FxSteps.describe(combo) + " did not open");
    }

    private static ListView listIn(Node node, int depth) {
        if (node instanceof ListView) {
            return (ListView) node;
        }
        if (node instanceof Parent && depth < 20) {
            for (Node child : ((Parent) node).getChildrenUnmodifiable()) {
                ListView list = listIn(child, depth + 1);
                if (list != null) {
                    return list;
                }
            }
        }
        return null;
    }

    private static Choice tab(final TabPane tabs, String value, Integer index) {
        List<String> texts = new ArrayList<String>();
        for (Tab tab : tabs.getTabs()) {
            texts.add(FxText.of(tab));
        }
        int i = pick(texts, value, index);
        final Tab tab = tabs.getTabs().get(i);
        if (tab.isDisabled()) {
            throw new NotReady("Tab " + Text.quote(texts.get(i)) + " is disabled");
        }
        return new Choice(texts.get(i)) {
            void choose() {
                if (!tabs.getTabs().contains(tab)) {
                    throw gone(text);
                }
                tabs.getSelectionModel().select(tab);
            }

            String instead() {
                Tab now = tabs.getSelectionModel().getSelectedItem();
                return now == tab ? null : now == null ? "nothing" : Text.quote(FxText.of(now));
            }
        };
    }

    /** A day, as a user picks it in the calendar: one that is disabled there cannot be chosen. */
    private static Choice date(final DatePicker picker, String value) {
        LocalDate parsed = null;
        String example = "";
        StringConverter<LocalDate> converter = picker.getConverter();
        try {
            example = ", or one as it is shown there, such as " + converter.toString(LocalDate.of(2027, 1, 31));
        } catch (RuntimeException e) {
            // the application's converter
        }
        if (!Text.isBlank(value)) {
            try {
                parsed = LocalDate.parse(value.trim());
            } catch (DateTimeParseException e) {
                try {
                    parsed = converter.fromString(value.trim());
                } catch (RuntimeException notShown) {
                    // said below
                }
            }
        }
        if (parsed == null) {
            throw new IllegalArgumentException(FxSteps.describe(picker) + " takes a date such as 2027-01-31" + example
                    + (value == null ? "; it has no positions" : "; not " + Text.quote(value)));
        }
        final LocalDate day = parsed;
        if (picker.getDayCellFactory() != null) {
            boolean disabled = false;
            try {
                DateCell cell = picker.getDayCellFactory().call(picker);
                cell.updateItem(day, false);
                disabled = cell.isDisable();
            } catch (RuntimeException e) {
                // the application's cell; the calendar would fail as well
            }
            if (disabled) {
                throw new NotReady("The day " + day + " is disabled in the calendar of " + FxSteps.describe(picker));
            }
        }
        return new Choice(day.toString()) {
            void choose() {
                picker.setValue(day);
                if (picker.isShowing()) {
                    picker.hide();
                }
            }

            String instead() {
                return day.equals(picker.getValue()) ? null
                        : picker.getValue() == null ? "nothing" : Text.quote(picker.getValue().toString());
            }
        };
    }

    private static Choice color(final ColorPicker picker, String value) {
        Color parsed;
        try {
            parsed = Color.web(value == null ? "" : value.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(FxSteps.describe(picker) + " takes a colour such as #3366cc or red"
                    + (value == null ? "; it has no positions" : "; not " + Text.quote(value)));
        }
        final Color color = parsed;
        return new Choice(FxSnapshot.hex(color)) {
            void choose() {
                picker.setValue(color);
                picker.fireEvent(new ActionEvent()); // as its palette does: the value alone does not tell onAction
                if (picker.isShowing()) {
                    picker.hide();
                }
            }

            String instead() {
                return color.equals(picker.getValue()) ? null
                        : picker.getValue() == null ? "nothing" : Text.quote(FxSnapshot.hex(picker.getValue()));
            }
        };
    }

    private static Choice entry(final Control control, String value, Integer index, String col) {
        needModel(control);
        final Entry entry;
        String text;
        if (control instanceof ListView) {
            ListView list = (ListView) control;
            FxCells cells = new FxCells();
            try {
                int i = index != null ? index : pick(texts(list, cells), value, null);
                Args.checkIndex(i, FxItems.rows(list), "index");
                entry = new Entry(control, cells, i, -1, index == null);
                text = entry.text;
            } finally {
                cells.close();
            }
        } else {
            entry = find(control, index, value, FxItems.column(control, col), "index");
            text = control instanceof TreeView ? entry.text
                    : "row " + entry.row + (!Text.isBlank(col) || index == null ? " col " + entry.col : "");
        }
        Node shown = inView(control, entry.row, Math.max(0, entry.col));
        if (shown != null && shown.isDisabled()) {
            throw new NotReady(FxSteps.describe(control) + " " + (control instanceof ListView ? "item" : "row") + " "
                    + entry.row + " " + Text.quote(entry.text, 60) + " is disabled");
        }
        return new Choice(text) {
            private int row;

            void choose() {
                row = entry.again();
                SelectionModel model = FxItemsRead.model(control);
                if (model instanceof TableSelectionModel) {
                    // what a click on the cell does
                    ((TableSelectionModel) model).clearAndSelect(row, FxItems.columns(control).get(entry.col));
                } else {
                    model.clearAndSelect(row);
                }
                inView(control, row, Math.max(0, entry.col));
            }

            String instead() {
                return isSelected(control, row, entry.col) ? null : FxItemsRead.selectionText(control);
            }
        };
    }

    private static List<String> texts(ListView list, FxCells cells) {
        List<String> texts = new ArrayList<String>();
        long end = System.nanoTime() + FxItems.SEARCH_MS * 1000000;
        for (int i = 0; i < FxItems.rows(list); i++) {
            // the UI stands still meanwhile, so in a very long list the rest goes by the values
            texts.add(System.nanoTime() < end ? cells.list(list, i).text
                    : FxText.oneLine(FxText.valueOf(list.getItems().get(i))));
        }
        return texts;
    }

    /** The cell of an entry after scrolling to it if it was not in view, or null if none can be had. */
    private static Node inView(Control control, int row, int column) {
        for (int i = 0; i < 2; i++) {
            FxCells cells = new FxCells();
            try {
                IndexedCell inRow = cells.onScreen(control).get(row);
                IndexedCell cell = inRow == null || !(FxItemsRead.model(control) instanceof TableSelectionModel) ? inRow
                        : cells.cellAt(control, row, FxItems.columns(control).get(column));
                if (cell != null && isWhollyShown(cell, control)) {
                    return cell;
                }
                if (i > 0) {
                    return cell;
                }
            } finally {
                cells.close();
            }
            FxItems.scrollTo(control, row, FxItemsRead.model(control) instanceof TableSelectionModel ? column : -1);
        }
        return null;
    }

    private static boolean isWhollyShown(Node cell, Control control) {
        double middle = cell.getLayoutBounds().getHeight() / 2;
        return !Pointer.isCutOff(cell, new Point2D(cell.getLayoutBounds().getMinX() + 1, middle));
    }

    private static boolean isSelected(Control control, int row, int column) {
        SelectionModel model = FxItemsRead.model(control);
        if (model instanceof TableSelectionModel && ((TableSelectionModel) model).isCellSelectionEnabled()) {
            List<TableColumnBase> columns = FxItems.columns(control);
            return column < columns.size() && ((TableSelectionModel) model).isSelected(row, columns.get(column));
        }
        return model != null && model.isSelected(row);
    }

    // ---------------------------------------------------------------- finding it again

    private static Stopped gone(String text) {
        return new Stopped("Did not select " + Text.quote(text, 60)
                + ": it is no longer there; the application removed it, or closed the node it is in.");
    }

    /** Where an item is now: at its old place, else wherever the same object is; -1 if it is gone. */
    private static int again(List<?> items, Object item, int before) {
        if (items == null) {
            return -1;
        }
        if (before < items.size() && items.get(before) == item) {
            return before;
        }
        for (int i = 0; item != null && i < items.size(); i++) {
            if (items.get(i) == item) {
                return i;
            }
        }
        return -1;
    }

    /** A row, item or node that was found, to be found again when it is its turn. */
    private static final class Entry {
        final Control control;
        final int row;
        /** The visible column that was found or asked for; 0 in a table without either, else -1. */
        final int col;
        final Object item;
        final String text;
        /** Whether it was found by what it shows, not by its position. */
        final boolean byText;

        Entry(Control control, FxCells cells, int row, int col, boolean byText) {
            this.byText = byText;
            this.control = control;
            this.row = row;
            this.col = control instanceof ListView || control instanceof TreeView ? -1 : col;
            this.item = items(control, cells).get(row);
            this.text = text(control, cells, row, this.col);
        }

        private static List<?> items(Control control, FxCells cells) {
            return control instanceof ListView ? ((ListView) control).getItems()
                    : control instanceof TableView ? ((TableView) control).getItems()
                    : new FxItemsTree(control, cells).rows();
        }

        private static String text(Control control, FxCells cells, int row, int col) {
            return control instanceof ListView ? cells.list((ListView) control, row).text
                    : control instanceof TreeView ? cells.tree((TreeView) control,
                    ((TreeView) control).getTreeItem(row), row).text : FxItems.text(control, cells, row, col).text;
        }

        /**
         * The row where the entry is now. An application may have put new objects in place of the old ones:
         * then what was named by its text is looked for again, and a position must still show the same.
         */
        int again() {
            FxCells cells = new FxCells();
            try {
                List<?> now = items(control, cells);
                int at = FxItemsSelect.again(now, item, row);
                if (at >= 0) {
                    return at;
                }
                if (text.length() > 0 && !FxItemsTree.isTree(control)) {
                    if (row < now.size() && text(control, cells, row, col).equals(text)) {
                        return row;
                    }
                    try {
                        if (byText) {
                            return control instanceof ListView ? FxItems.findListItem((ListView) control, cells, text)
                                    : FxItems.findCell(control, cells, text, col)[0];
                        }
                    } catch (IllegalArgumentException e) {
                        // gone
                    }
                }
                throw gone(text);
            } finally {
                cells.close();
            }
        }
    }

    /** The entry at a row, or the one that shows value; in a tree at the path value, expanded on the way. */
    private static Entry find(Control control, Integer row, String value, Integer col, String what) {
        FxCells cells = new FxCells();
        try {
            int column = col == null ? 0 : col;
            int found;
            if (row != null) {
                found = row;
            } else if (control instanceof ListView) {
                found = FxItems.findListItem((ListView) control, cells, value);
            } else if (control instanceof TreeView) {
                FxItemsTree nodes = new FxItemsTree(control, cells);
                found = nodes.shownRow(nodes.find(value, true));
            } else {
                int[] cell = FxItems.locate(control, cells, value, col);
                found = cell[0];
                column = cell[1];
            }
            boolean table = control instanceof TableView || control instanceof TreeTableView;
            Args.checkIndex(found, FxItems.rows(control), table ? "row" : what);
            if (table) {
                Args.checkIndex(column, FxItems.columns(control).size(), "col");
            }
            return new Entry(control, cells, found, column, row == null);
        } finally {
            cells.close();
        }
    }

    // ---------------------------------------------------------------- several entries

    /** A click of a multi-selection: on an entry, with modifier keys, perhaps only if (not) selected. */
    private static final class PickClick {
        static final int ALWAYS = 0;
        static final int IF_SELECTED = 1;
        static final int IF_NOT_SELECTED = 2;
        final Entry entry;
        /** Whether the cell in the entry's column was asked for, not just its row. */
        final boolean inColumn;
        final String modifiers;
        final int when;

        PickClick(Entry entry, boolean inColumn, boolean ctrl, boolean shift, int when) {
            this.entry = entry;
            this.inColumn = inColumn;
            this.modifiers = (ctrl ? Keys.MAC ? "Meta+" : "Ctrl+" : "") + (shift ? "Shift" : "");
            this.when = when;
        }
    }

    /**
     * Selects several entries of a list, table or tree like a user, with real clicks: the first entry with a
     * plain click (Ctrl with add=true), the others with Ctrl, a range's end with Shift (Ctrl+Shift after the
     * first). deselect=true Ctrl-clicks the entries that are selected.
     */
    private Result selectMany(final Map<String, String> p) throws Exception {
        final Object element = FxSteps.resolve(locators, p, "ref");
        final boolean add = "true".equalsIgnoreCase(p.get("add"));
        final boolean deselect = "true".equalsIgnoreCase(p.get("deselect"));
        final List<Pick> picks = Picks.parse(p);
        final String[] in = new String[1];
        final boolean[] closes = new boolean[1];
        StringBuilder waited = new StringBuilder();
        final List<PickClick> clicks = FxSteps.whenUsable(element instanceof Node ? (Node) element : null, p, waited,
                new Callable<List<PickClick>>() {
            public List<PickClick> call() {
                in[0] = FxSteps.describe(element);
                if (element instanceof Node) {
                    FxSteps.ensureUsableByKeys((Node) element);
                }
                if (!FxItems.isVirtual(element)) {
                    throw new IllegalArgumentException("Several entries can be selected in lists, tables and trees, "
                            + "not in " + in[0]);
                }
                needModel((Control) element);
                closes[0] = isListOfCombo(element);
                // every entry is found first, so that a missing one stops before any click
                List<PickClick> found = clicks((Control) element, picks,
                        FxItems.column((Control) element, p.get("col")), add, deselect);
                if (!deselect) {
                    aim((Control) element, found.get(0)).spot(); // waits for the first one as click does
                }
                return found;
            }
        });

        final Control control = (Control) element;
        List<Runnable> steps = new ArrayList<Runnable>();
        for (final PickClick click : clicks) {
            final Pointer.Aim aim = aim(control, click);
            steps.addAll(Pointer.click(aim, 1, MouseButton.PRIMARY, Keys.Modifiers.parse(click.modifiers),
                    click.when == PickClick.ALWAYS ? null : new Callable<Boolean>() {
                public Boolean call() {
                    try {
                        if (click.when == PickClick.IF_SELECTED
                                && !FxItemsRead.selected(control).contains(click.entry.again())) {
                            return false; // no need to scroll there
                        }
                        Pointer.Spot spot = aim.spot();
                        return isSelected(control, spot.row, spot.col) == (click.when == PickClick.IF_SELECTED);
                    } catch (RuntimeException e) {
                        return true; // asked again when the mouse arrives, which reports it
                    }
                }
            }));
        }
        final String[] outcome = {""};
        final boolean several = picks.size() > 1 || picks.get(0).range() || add;
        if (!closes[0]) {
            steps.add(new Runnable() {
                public void run() {
                    outcome[0] = "\nNow selected: " + FxItemsRead.selectionText(control) + "."
                            + (several && FxItemsRead.selectionMode(control).equals("single") ? "\n"
                            + FxSteps.describe(control) + " allows only one selected entry (its selection mode), "
                            + "as for a user." : "");
                }
            });
        }
        StringBuilder labels = new StringBuilder();
        for (Pick pick : picks) {
            labels.append(labels.length() > 0 ? ", " : "").append(pick.label());
        }
        Result result = FxSteps.perform(waited + (deselect ? "Deselected " : add ? "Added to the selection "
                : "Selected ") + labels + " in " + in[0] + (closes[0] ? "" : Keys.MAC ? " (Cmd/Shift clicks)"
                : " (Ctrl/Shift clicks)"), steps, 0);
        return new Result(result.message + outcome[0], result.settled, result.failed);
    }

    private static List<PickClick> clicks(Control control, List<Pick> picks, Integer col, boolean add,
                                          boolean deselect) {
        List<PickClick> clicks = new ArrayList<PickClick>();
        for (Pick pick : picks) {
            Entry from = find(control, pick.row, pick.value, col, "row");
            Entry to = pick.range() ? find(control, pick.toRow, pick.toValue, col, "row") : null;
            boolean fromCell = col != null || pick.value != null;
            boolean toCell = col != null || pick.toValue != null;
            if (deselect && to != null) {
                for (int row = Math.min(from.row, to.row); row <= Math.max(from.row, to.row); row++) {
                    clicks.add(new PickClick(find(control, row, null, col, "row"), col != null, true, false,
                            PickClick.IF_SELECTED));
                }
            } else if (deselect) {
                clicks.add(new PickClick(from, fromCell, true, false, PickClick.IF_SELECTED));
            } else {
                boolean ctrl = add || !clicks.isEmpty();
                clicks.add(new PickClick(from, fromCell, ctrl, false,
                        ctrl ? PickClick.IF_NOT_SELECTED : PickClick.ALWAYS));
                if (to != null) {
                    clicks.add(new PickClick(to, toCell, ctrl, true, PickClick.ALWAYS));
                }
            }
        }
        return clicks;
    }

    /** Where a click selects an entry and does nothing else. */
    private static Pointer.Aim aim(final Control control, final PickClick click) {
        return new Pointer.Aim() {
            public Pointer.Spot spot() {
                FxSteps.ensureUsable(control);
                int row = click.entry.again();
                String text = " " + Text.quote(click.entry.text, 60);
                Pointer.Spot spot = null;
                if (click.entry.col < 0) {
                    spot = beside(FxItems.bring(control, row, -1, (control instanceof TreeView ? " node"
                            : " item " + row) + text));
                } else {
                    String what = " row " + row + " col ";
                    if (click.inColumn) {
                        spot = beside(FxItems.bring(control, row, click.entry.col, what + click.entry.col + text));
                    }
                    if (spot == null) {
                        int column = selectionColumn(control, row);
                        spot = beside(FxItems.bring(control, row, column, what + column + text));
                    }
                }
                if (spot == null) {
                    throw new NotReady(FxSteps.describe(control) + (click.entry.col < 0 ? " item "
                            : " row ") + row + text + " is covered by controls "
                            + "of its own", "; a click there would use them. Use click on it instead");
                }
                Pointer.ensureReachable(spot.node, spot.point, control);
                return spot;
            }
        };
    }

    /**
     * The column to click to select a row: the first in view without a control in it, if possible one the user
     * cannot edit there either; else the first.
     */
    private static int selectionColumn(Control table, int row) {
        FxCells cells = new FxCells();
        try {
            if (cells.onScreen(table).get(row) == null) {
                cells.close();
                FxItems.scrollTo(table, row, -1);
            }
            boolean editable = table instanceof TableView ? ((TableView) table).isEditable()
                    : ((TreeTableView) table).isEditable();
            List<TableColumnBase> columns = FxItems.columns(table);
            int plain = -1;
            for (int col = 0; col < columns.size(); col++) {
                IndexedCell cell = cells.cellAt(table, row, columns.get(col));
                if (cell == null || cell.isDisabled() || hasControl(cell, 0)) {
                    continue;
                }
                if (!editable || !columns.get(col).isEditable() || !cell.isEditable()) {
                    return col;
                }
                plain = plain < 0 ? col : plain;
            }
            return Math.max(0, plain);
        } finally {
            cells.close();
        }
    }

    private static boolean hasControl(Node node, int depth) {
        if (depth > 0 && Pointer.takesClicks(node)) {
            return true;
        }
        if (node instanceof Parent && depth < 20) {
            for (Node child : ((Parent) node).getChildrenUnmodifiable()) {
                if (child.isVisible() && hasControl(child, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The spot, or one in the same cell where no control of the cell is; null if they fill it. */
    static Pointer.Spot beside(Pointer.Spot spot) {
        if (!isOnControl(spot.node, spot.point)) {
            return spot;
        }
        Bounds box = spot.node.getLayoutBounds();
        double y = (box.getMinY() + box.getMaxY()) / 2;
        for (double x : new double[]{box.getMinX() + 3, box.getMaxX() - 4, box.getMinX() + box.getWidth() / 4,
                box.getMinX() + box.getWidth() * 3 / 4}) {
            Point2D point = new Point2D(x, y);
            if (!Pointer.isCutOff(spot.node, point) && !isOnControl(spot.node, point)) {
                return new Pointer.Spot(spot.node, point, spot.what, spot.row, spot.col);
            }
        }
        return null;
    }

    private static boolean isOnControl(Node cell, Point2D point) {
        Point2D at = cell.localToScene(point, true);
        Node hit = FxInternals.pick(cell.getScene(), at.getX(), at.getY());
        if (hit == null || !Pointer.isInside(hit, cell)) {
            return false; // something on top: reported as such
        }
        for (Node in = hit; in != null && in != cell; in = in.getParent()) {
            if (Pointer.takesClicks(in)) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- expand_node

    /** Expands (or collapses) a tree node given by its path; ancestors are expanded on the way. */
    Result expand(Map<String, String> p) throws Exception {
        final Object element = FxSteps.resolve(locators, p, "ref");
        final String path = p.get("path");
        if (Text.isBlank(path)) {
            throw new IllegalArgumentException("Missing parameter: path (e.g. \"Root/Child\")");
        }
        final boolean collapse = "true".equalsIgnoreCase(p.get("collapse"));
        final String[] in = new String[1];
        StringBuilder waited = new StringBuilder();
        final TreeItem node = FxSteps.whenUsable(element instanceof Node ? (Node) element : null, p, waited,
                new Callable<TreeItem>() {
            public TreeItem call() {
                in[0] = FxSteps.describe(element);
                if (element instanceof Node) {
                    FxSteps.ensureUsableByKeys((Node) element);
                }
                if (!FxItemsTree.isTree(element)) {
                    throw new IllegalArgumentException(in[0] + " is not a tree" + (element instanceof TitledPane
                            && ((TitledPane) element).isCollapsible()
                            ? "; to open or close it, click its title (x=20, y=10)" : ""));
                }
                FxCells cells = new FxCells();
                FxItemsTree tree = new FxItemsTree((Control) element, cells);
                try {
                    TreeItem found = tree.find(path, true);
                    String closed = tree.closedAbove(found);
                    if (closed != null) {
                        throw new IllegalArgumentException(closed);
                    }
                    return found;
                } finally {
                    tree.close();
                    cells.close();
                }
            }
        });
        final Control control = (Control) element;
        final String[] outcome = {""};
        List<Runnable> steps = new ArrayList<Runnable>();
        steps.add(new Runnable() {
            public void run() {
                if (!node.isLeaf()) {
                    node.setExpanded(!collapse);
                }
                int row = row(control, node);
                if (row >= 0) {
                    inView(control, row, 0);
                }
            }
        });
        steps.add(new Runnable() {
            public void run() {
                String closed = closedAbove(control, node);
                if (closed != null) {
                    throw new Stopped(closed + ".");
                }
                if (node.isLeaf()) {
                    outcome[0] = "\nThe node is a leaf; it has nothing to expand.";
                } else if (node.isExpanded() == collapse) {
                    outcome[0] = "\nThe application did not let the node " + (collapse ? "collapse" : "expand")
                            + " (it was " + (collapse ? "expanded" : "collapsed") + " again at once).";
                }
            }
        });
        Result result = FxSteps.perform(waited + (collapse ? "Collapsed " : "Expanded ") + Text.quote(path) + " in "
                + in[0], steps, 0);
        if (!collapse && outcome[0].length() == 0 && result.settled && !result.failed) {
            outcome[0] = children(control, node);
        }
        return new Result(result.message + outcome[0], result.settled, result.failed);
    }

    /**
     * Request threads only: how many children an expanded node has. An application that loads them in the
     * background shows one entry in their place until then ("Loading..."), so one such entry is waited for.
     */
    private static String children(final Control control, final TreeItem node) throws Exception {
        long begun = System.nanoTime();
        while (true) {
            final String[] only = new String[1];
            int count = FxThread.call(new Callable<Integer>() {
                public Integer call() {
                    List<TreeItem> children = node.getChildren();
                    if (children.size() == 1 && children.get(0).isLeaf()) {
                        FxCells cells = new FxCells();
                        FxItemsTree tree = new FxItemsTree(control, cells);
                        try {
                            only[0] = tree.text(children.get(0)).text.trim();
                        } finally {
                            tree.close();
                            cells.close();
                        }
                    }
                    return children.size();
                }
            }, FxThread.CHECK_TIMEOUT_MS);
            boolean waiting = only[0] != null && (only[0].length() == 0 || only[0].endsWith("\u2026")
                    || only[0].endsWith("..."));
            if (count > 0 && only[0] == null
                    || System.nanoTime() - begun > (waiting ? LOADING_MS : MAYBE_LOADING_MS) * 1000000) {
                return "\nIt has " + count + " children." + (waiting ? " It still shows " + Text.quote(only[0])
                        + ": the application has not loaded them yet; use wait_for." : "");
            }
            Waiting.sleep(100);
        }
    }

    private static String closedAbove(Control control, TreeItem node) {
        FxCells cells = new FxCells();
        FxItemsTree tree = new FxItemsTree(control, cells);
        try {
            return tree.closedAbove(node);
        } finally {
            tree.close();
            cells.close();
        }
    }

    private static int row(Control control, TreeItem node) {
        FxCells cells = new FxCells();
        try {
            return new FxItemsTree(control, cells).row(node);
        } finally {
            cells.close();
        }
    }
}
