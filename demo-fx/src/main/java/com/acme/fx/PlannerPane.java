package com.acme.fx;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.Slider;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.ComboBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import java.util.ArrayList;
import java.util.List;

/**
 * Drag and drop between lists, a table and a drop zone, multi-select lists, a split pane, a zoom
 * slider and a map that pans with the mouse. Next to the map: a panel that is clicked as a whole,
 * and a lock that lays a panel over the map, which then takes the mouse instead of it.
 */
public class PlannerPane extends BorderPane {

    static class Assignment {
        final StringProperty task;
        final StringProperty owner;
        final StringProperty hours;

        Assignment(String task, String owner, String hours) {
            this.task = new SimpleStringProperty(task);
            this.owner = new SimpleStringProperty(owner);
            this.hours = new SimpleStringProperty(hours);
        }
    }

    private final Label status;
    private ListView<String> lstBacklog;
    private ListView<String> lstWeek;
    private TableView<Assignment> tblAssignments;
    private Label lblTrash;
    private SplitPane splitPlanner;
    private MapCanvas mapCanvas;
    private Label lblPointer;
    private Slider sldZoom;
    private Label lblMapStatus;
    private HBox pnlHome;
    private BorderPane pnlMapLock;
    private CheckBox chkLockMap;

    // the drag that is under way
    private ListView<String> dragSource;
    private ListView<String> importedInto;
    private List<Integer> dragIndices;
    private int addIndex = -1;
    private int addCount;

    public PlannerPane(Label status) {
        this.status = status;
        initComponents();
    }

    private void initComponents() {
        setPadding(new Insets(8));

        lstBacklog = taskList("Design review", "Write tests", "Fix login bug", "Update docs",
                "Plan sprint", "Release 3.3", "Clean up logs");
        lstWeek = taskList("Customer call");

        tblAssignments = assignmentTable();

        lblTrash = new Label("Drop tasks here to delete them");
        lblTrash.setStyle("-fx-border-color: gray; -fx-border-style: dashed;");
        lblTrash.setAlignment(Pos.CENTER);
        lblTrash.setMaxWidth(Double.MAX_VALUE);
        lblTrash.setMinHeight(36);
        lblTrash.setOnDragOver(e -> {
            Dragboard board = e.getDragboard();
            if (board.hasString() && board.getTransferModes().contains(TransferMode.MOVE)) {
                e.acceptTransferModes(TransferMode.MOVE);
            }
            e.consume();
        });
        lblTrash.setOnDragDropped(e -> {
            int count = e.getDragboard().getString().split("\n").length;
            status.setText("Deleted " + count + (count == 1 ? " task" : " tasks"));
            e.setDropCompleted(true);
            e.consume();
        });

        VBox left = new VBox(4);
        addLabeled(left, "Backlog:", lstBacklog);
        addLabeled(left, "This week:", lstWeek);
        addLabeled(left, "Assignments:", tblAssignments);
        left.getChildren().add(lblTrash);

        mapCanvas = new MapCanvas();
        sldZoom = new Slider(25, 400, 100);
        sldZoom.setMajorTickUnit(75);
        sldZoom.setMinorTickCount(0);
        sldZoom.setShowTickMarks(true);
        lblMapStatus = new Label(mapCanvas.describeView());
        lblPointer = new Label(mapCanvas.describePointer());
        mapCanvas.setOnChange(() -> {
            lblMapStatus.setText(mapCanvas.describeView());
            lblPointer.setText(mapCanvas.describePointer());
            int percent = (int) Math.round(mapCanvas.getZoom() * 100);
            if (Math.round(sldZoom.getValue()) != percent) {
                sldZoom.setValue(percent);
            }
        });
        sldZoom.valueProperty().addListener((observable, old, value) -> {
            if (Math.round(mapCanvas.getZoom() * 100) != Math.round(value.doubleValue())) {
                mapCanvas.setZoom(Math.round(value.doubleValue()) / 100.0);
            }
        });
        Label lblZoom = new Label("Zoom:");
        lblZoom.setLabelFor(sldZoom);
        HBox zoomRow = new HBox(6, lblZoom, sldZoom);
        HBox.setHgrow(sldZoom, Priority.ALWAYS);

        // A card: the pane handles the click, the labels inside it have no handlers.
        pnlHome = new HBox(6, new Label(" Old Town"), new Label("Click to center the map"));
        pnlHome.setStyle("-fx-border-color: lightgray;");
        pnlHome.setOnMouseClicked(e -> mapCanvas.home());
        pnlHome.setOnMouseEntered(e -> pnlHome.setStyle("-fx-border-color: darkgray;"));
        pnlHome.setOnMouseExited(e -> pnlHome.setStyle("-fx-border-color: lightgray;"));
        // A lock: a pane over the map that takes the mouse, as a "please wait" layer does.
        pnlMapLock = new BorderPane();
        pnlMapLock.setTop(new Label("Map is locked"));
        BorderPane.setAlignment(pnlMapLock.getTop(), Pos.CENTER);
        pnlMapLock.setVisible(false);
        StackPane mapLayers = new StackPane(mapCanvas, pnlMapLock);
        chkLockMap = new CheckBox("Lock map");
        chkLockMap.setOnAction(e -> pnlMapLock.setVisible(chkLockMap.isSelected()));
        HBox mapTop = new HBox(6, pnlHome, chkLockMap);
        HBox.setHgrow(pnlHome, Priority.ALWAYS);

        VBox bottom = new VBox(zoomRow, lblMapStatus, lblPointer);
        BorderPane right = new BorderPane();
        right.setTop(mapTop);
        right.setCenter(mapLayers);
        right.setBottom(bottom);

        splitPlanner = new SplitPane(left, right);
        splitPlanner.setDividerPositions(0.34);
        setCenter(splitPlanner);
    }

    private TableView<Assignment> assignmentTable() {
        // Edited in place: the task by typing, the owner from a combo box.
        TableView<Assignment> table = new TableView<>();
        table.setEditable(true);
        table.setPrefSize(200, 90);
        TableColumn<Assignment, String> colTask = new TableColumn<>("Task");
        colTask.setCellValueFactory(c -> c.getValue().task);
        colTask.setCellFactory(TextFieldTableCell.forTableColumn());
        TableColumn<Assignment, String> colOwner = new TableColumn<>("Owner");
        colOwner.setCellValueFactory(c -> c.getValue().owner);
        colOwner.setCellFactory(ComboBoxTableCell.forTableColumn("(unassigned)", "Elif", "Mert", "Selin"));
        TableColumn<Assignment, String> colHours = new TableColumn<>("Hours");
        colHours.setCellValueFactory(c -> c.getValue().hours);
        colHours.setEditable(false);
        colHours.setPrefWidth(50);
        table.getColumns().add(colTask);
        table.getColumns().add(colOwner);
        table.getColumns().add(colHours);
        table.getItems().add(new Assignment("Budget 2025", "Elif", "12"));

        // Dropped tasks become rows; the table itself is not a drag source.
        table.setRowFactory(view -> {
            TableRow<Assignment> row = new TableRow<>();
            row.setOnDragOver(this::acceptTasks);
            row.setOnDragDropped(e -> {
                int index = row.isEmpty() ? table.getItems().size()
                        : row.getIndex() + (e.getY() > row.getHeight() / 2 ? 1 : 0);
                assign(e, index);
            });
            return row;
        });
        table.setOnDragOver(this::acceptTasks);
        table.setOnDragDropped(e -> assign(e, table.getItems().size()));
        return table;
    }

    private void acceptTasks(DragEvent e) {
        if (e.getDragboard().hasString()) {
            e.acceptTransferModes(TransferMode.COPY_OR_MOVE);
        }
        e.consume();
    }

    private void assign(DragEvent e, int index) {
        String[] tasks = e.getDragboard().getString().split("\n");
        for (String task : tasks) {
            tblAssignments.getItems().add(index++, new Assignment(task, "(unassigned)", ""));
        }
        status.setText("Assigned " + tasks.length + (tasks.length == 1 ? " task" : " tasks"));
        e.setDropCompleted(true);
        e.consume();
    }

    /** A list of tasks that moves, copies and reorders them by drag and drop. */
    private ListView<String> taskList(String... tasks) {
        ListView<String> list = new ListView<>(FXCollections.observableArrayList(tasks));
        list.setPrefSize(200, 90);
        list.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        list.setCellFactory(view -> {
            ListCell<String> cell = new ListCell<String>() {
                @Override
                protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty ? null : item);
                }
            };
            cell.setOnDragDetected(e -> {
                if (cell.isEmpty()) {
                    return;
                }
                dragSource = list;
                dragIndices = new ArrayList<>(list.getSelectionModel().getSelectedIndices());
                Dragboard board = cell.startDragAndDrop(TransferMode.COPY_OR_MOVE);
                ClipboardContent content = new ClipboardContent();
                content.putString(String.join("\n", list.getSelectionModel().getSelectedItems()));
                board.setContent(content);
                e.consume();
            });
            cell.setOnDragOver(this::acceptTasks);
            cell.setOnDragDropped(e -> {
                int index = cell.isEmpty() ? list.getItems().size()
                        : cell.getIndex() + (e.getY() > cell.getHeight() / 2 ? 1 : 0);
                drop(e, list, index);
            });
            return cell;
        });
        list.setOnDragOver(this::acceptTasks);
        list.setOnDragDropped(e -> drop(e, list, list.getItems().size()));
        list.setOnDragDone(e -> finishDrag(e.getTransferMode()));
        return list;
    }

    private void drop(DragEvent e, ListView<String> target, int index) {
        e.consume();
        if (target == dragSource && dragIndices != null && !dragIndices.isEmpty()
                && index >= dragIndices.get(0) && index <= dragIndices.get(dragIndices.size() - 1) + 1) {
            dragIndices = null; // dropped onto itself: nothing to do
            return;
        }
        String[] tasks = e.getDragboard().getString().split("\n");
        importedInto = target;
        addIndex = index;
        addCount = tasks.length;
        for (String task : tasks) {
            target.getItems().add(index++, task);
        }
        target.getSelectionModel().clearSelection();
        target.getSelectionModel().selectRange(addIndex, addIndex + addCount);
        status.setText((e.getTransferMode() == TransferMode.COPY ? "Copied " : "Moved ") + tasks.length
                + (tasks.length == 1 ? " task" : " tasks") + " to " + (target == lstWeek ? "This week" : "Backlog"));
        e.setDropCompleted(true);
    }

    private void finishDrag(TransferMode mode) {
        if (mode == TransferMode.MOVE && dragIndices != null && dragSource != null) {
            List<Integer> indices = new ArrayList<>(dragIndices);
            if (importedInto == dragSource && addCount > 0) {
                for (int i = 0; i < indices.size(); i++) {
                    if (indices.get(i) >= addIndex) {
                        indices.set(i, indices.get(i) + addCount);
                    }
                }
            }
            for (int i = indices.size() - 1; i >= 0; i--) {
                dragSource.getItems().remove((int) indices.get(i));
            }
        }
        dragSource = null;
        dragIndices = null;
        importedInto = null;
        addIndex = -1;
        addCount = 0;
    }

    private static void addLabeled(VBox panel, String text, javafx.scene.control.Control field) {
        Label label = new Label(text);
        label.setLabelFor(field);
        VBox.setVgrow(field, Priority.ALWAYS);
        panel.getChildren().addAll(label, field);
    }
}
