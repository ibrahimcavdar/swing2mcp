package com.acme.fx;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** Virtualised and tree shaped controls. */
public class LabDataPane extends GridPane {

    static class Item {
        final int id;
        final StringProperty name;
        final int quantity;
        final BooleanProperty selected = new SimpleBooleanProperty();

        Item(int id) {
            this.id = id;
            this.name = new SimpleStringProperty("Item " + id);
            this.quantity = id * 37 % 100;
        }
    }

    static class Person {
        final String name;
        final String role;

        Person(String name, String role) {
            this.name = name;
            this.role = role;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** A tree node that creates its children when they are first asked for. */
    static class LazyItem extends TreeItem<String> {
        private final int depth;
        private boolean loaded;

        LazyItem(String value, int depth) {
            super(value);
            this.depth = depth;
        }

        @Override
        public boolean isLeaf() {
            return depth >= 3;
        }

        @Override
        public ObservableList<TreeItem<String>> getChildren() {
            ObservableList<TreeItem<String>> children = super.getChildren();
            if (!loaded && !isLeaf()) {
                loaded = true;
                List<TreeItem<String>> created = new ArrayList<>();
                for (int i = 1; i <= 4; i++) {
                    created.add(new LazyItem(getValue() + "." + i, depth + 1));
                }
                children.setAll(created);
            }
            return children;
        }
    }

    private final Label status;
    private TableView<Item> tblItems;
    private TreeTableView<String[]> ttvProjects;
    private TreeView<String> treeLazy;
    private ListView<Person> lstPeople;

    public LabDataPane(Label status) {
        this.status = status;
        setPadding(new Insets(8));
        setHgap(8);
        setVgap(8);

        tblItems = itemTable();
        add(labeled("Items (1000 rows):", tblItems), 0, 0, 3, 1);

        ttvProjects = projectTable();
        add(labeled("Projects:", ttvProjects), 0, 1);

        treeLazy = new TreeView<>(new LazyItem("Node", 0));
        treeLazy.getRoot().setExpanded(true);
        treeLazy.getSelectionModel().selectedItemProperty().addListener((observable, old, item) -> {
            if (item != null) {
                status.setText("Node selected: " + item.getValue());
            }
        });
        add(labeled("Lazy tree:", treeLazy), 1, 1);

        lstPeople = peopleList();
        add(labeled("People:", lstPeople), 2, 1);

        for (int percent : new int[]{45, 25, 30}) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(percent);
            getColumnConstraints().add(column);
        }
        for (int i = 0; i < 2; i++) {
            RowConstraints row = new RowConstraints();
            row.setPercentHeight(50);
            getRowConstraints().add(row);
        }
    }

    private static VBox labeled(String text, Region field) {
        Label label = new Label(text);
        label.setLabelFor(field);
        VBox.setVgrow(field, Priority.ALWAYS);
        return new VBox(4, label, field);
    }

    private TableView<Item> itemTable() {
        ObservableList<Item> items = FXCollections.observableArrayList();
        for (int i = 1; i <= 1000; i++) {
            Item item = new Item(i);
            item.selected.addListener((observable, was, selected) ->
                    status.setText(item.name.get() + (selected ? " checked" : " unchecked")));
            items.add(item);
        }
        TableView<Item> table = new TableView<>(items);
        table.setEditable(true);

        TableColumn<Item, Integer> colId = new TableColumn<>("Id");
        colId.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().id));
        TableColumn<Item, String> colName = new TableColumn<>("Name");
        colName.setCellValueFactory(c -> c.getValue().name);
        colName.setCellFactory(TextFieldTableCell.forTableColumn());
        colName.setOnEditCommit(e -> {
            e.getRowValue().name.set(e.getNewValue());
            status.setText("Renamed item " + e.getRowValue().id + " to " + e.getNewValue());
        });
        colName.setPrefWidth(220);
        TableColumn<Item, Integer> colQuantity = new TableColumn<>("Qty");
        colQuantity.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().quantity));
        TableColumn<Item, Boolean> colSelected = new TableColumn<>("Selected");
        colSelected.setCellValueFactory(c -> c.getValue().selected);
        colSelected.setCellFactory(CheckBoxTableCell.forTableColumn(colSelected));
        TableColumn<Item, Void> colAction = new TableColumn<>("Action");
        colAction.setCellFactory(column -> new TableCell<Item, Void>() {
            private final Button button = new Button("Open");

            {
                button.setOnAction(e -> status.setText("Opened " + getTableView().getItems().get(getIndex()).name.get()));
            }

            @Override
            protected void updateItem(Void value, boolean empty) {
                super.updateItem(value, empty);
                setGraphic(empty ? null : button);
            }
        });
        table.getColumns().add(colId);
        table.getColumns().add(colName);
        table.getColumns().add(colQuantity);
        table.getColumns().add(colSelected);
        table.getColumns().add(colAction);
        return table;
    }

    private static TreeItem<String[]> node(String name, String owner, String hours) {
        return new TreeItem<>(new String[]{name, owner, hours});
    }

    private TreeTableView<String[]> projectTable() {
        TreeItem<String[]> root = node("Projects", "", "");
        root.setExpanded(true);
        TreeItem<String[]> apollo = node("Apollo", "Elif", "120");
        apollo.getChildren().add(node("Design", "Mert", "40"));
        apollo.getChildren().add(node("Build", "Selin", "80"));
        TreeItem<String[]> hermes = node("Hermes", "Mert", "60");
        hermes.getChildren().add(node("Testing", "Elif", "60"));
        root.getChildren().add(apollo);
        root.getChildren().add(hermes);

        TreeTableView<String[]> table = new TreeTableView<>(root);
        String[] titles = {"Name", "Owner", "Hours"};
        for (int i = 0; i < titles.length; i++) {
            final int index = i;
            TreeTableColumn<String[], String> column = new TreeTableColumn<>(titles[i]);
            column.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().getValue()[index]));
            column.setPrefWidth(i == 0 ? 160 : 70);
            table.getColumns().add(column);
        }
        table.getSelectionModel().selectedItemProperty().addListener((observable, old, item) -> {
            if (item != null) {
                status.setText("Project selected: " + item.getValue()[0]);
            }
        });
        return table;
    }

    private ListView<Person> peopleList() {
        ListView<Person> list = new ListView<>(FXCollections.observableArrayList(
                new Person("Ayşe Yılmaz", "Manager"), new Person("Mehmet Demir", "Developer"),
                new Person("Zeynep Kaya", "Tester"), new Person("Ali Çelik", "Designer"),
                new Person("Elif Şahin", "Developer")));
        list.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        // The cell shows its item with its own controls; it has no text of its own.
        list.setCellFactory(view -> new ListCell<Person>() {
            private final Label name = new Label();
            private final Label role = new Label();
            private final Region gap = new Region();
            private final HBox box = new HBox(6, name, gap, role);

            {
                HBox.setHgrow(gap, Priority.ALWAYS);
                role.setStyle("-fx-font-style: italic;");
            }

            @Override
            protected void updateItem(Person person, boolean empty) {
                super.updateItem(person, empty);
                if (empty || person == null) {
                    setGraphic(null);
                } else {
                    name.setText(person.name);
                    role.setText(person.role);
                    setGraphic(box);
                }
            }
        });
        list.getSelectionModel().getSelectedItems().addListener((ListChangeListener<Person>) change ->
                status.setText("People selected: " + list.getSelectionModel().getSelectedItems()));
        return list;
    }
}
