package com.acme.fx;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DateCell;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;

import java.time.LocalDate;

/** Lists and trees: filtered, with equal items, with items that cannot be chosen or opened. */
public class LabListsPane extends GridPane {

    /** Two tags with the same name are equal. */
    static final class Tag {
        final String name;

        Tag(String name) {
            this.name = name;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Tag && ((Tag) other).name.equals(name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private final Label status;

    public LabListsPane(Label status) {
        this.status = status;
        setPadding(new Insets(8));
        setHgap(8);
        setVgap(8);
        add(filtered(), 0, 0);
        add(equalItems(), 1, 0);
        add(disabledItems(), 2, 0);
        add(Ui.labeled("Folders:", folders()), 0, 1);
        add(Ui.labeled("Versions:", duplicates()), 1, 1);
        add(Ui.labeled("Permissions:", refusing()), 2, 1);
        for (int i = 0; i < 3; i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(100.0 / 3);
            getColumnConstraints().add(column);
        }
    }

    private <T> ListView<T> list(ListView<T> list, String what) {
        list.setPrefHeight(130);
        list.getSelectionModel().selectedIndexProperty().addListener((observable, old, index) -> {
            if (index.intValue() >= 0) {
                status.setText(what + " " + index + ": " + list.getItems().get(index.intValue()));
            }
        });
        return list;
    }

    private VBox filtered() {
        FilteredList<String> cities = new FilteredList<>(FXCollections.observableArrayList(
                "Adana", "Ankara", "Antalya", "Bursa", "Denizli", "Edirne", "Eskişehir", "İstanbul", "İzmir"),
                city -> true);
        TextField find = new TextField();
        find.textProperty().addListener((observable, old, text) ->
                cities.setPredicate(city -> city.toLowerCase().contains(text.toLowerCase())));
        VBox box = Ui.labeled("Find city:", find);
        box.getChildren().add(list(new ListView<>(cities), "City"));
        return box;
    }

    private VBox equalItems() {
        ListView<String> copies = new ListView<>(FXCollections.observableArrayList(
                new String("Copy"), new String("Copy"), "Original"));
        list(copies, "Document").setPrefHeight(80);
        ListView<Tag> tags = new ListView<>(FXCollections.observableArrayList(new Tag("urgent"), new Tag("urgent")));
        list(tags, "Tag").setPrefHeight(60);
        VBox box = Ui.labeled("Documents:", copies);
        box.getChildren().add(Ui.labeled("Tags:", tags));
        return box;
    }

    private VBox disabledItems() {
        LocalDate today = LocalDate.of(2025, 6, 16);
        DatePicker delivery = new DatePicker();
        delivery.setOnShowing(e -> {
            if (delivery.getValue() == null) {
                delivery.setValue(today);
            }
        });
        delivery.setDayCellFactory(picker -> new DateCell() {
            @Override
            public void updateItem(LocalDate day, boolean empty) {
                super.updateItem(day, empty);
                setDisable(empty || day.isBefore(today) || day.getDayOfWeek().getValue() > 5);
            }
        });
        delivery.setOnAction(e -> status.setText("Delivery: " + delivery.getValue()));

        ComboBox<String> shipping = new ComboBox<>(FXCollections.observableArrayList("Post", "Courier", "Drone"));
        shipping.setCellFactory(view -> soldOut("Drone"));
        shipping.setOnAction(e -> status.setText("Shipping by " + shipping.getValue()));

        ListView<String> plans = new ListView<>(FXCollections.observableArrayList("Free", "Basic", "Retired plan"));
        plans.setCellFactory(view -> soldOut("Retired plan"));
        list(plans, "Plan").setPrefHeight(80);

        VBox box = Ui.labeled("Delivery date:", delivery);
        box.getChildren().addAll(Ui.labeled("Shipping:", shipping), Ui.labeled("Plans:", plans));
        return box;
    }

    private static ListCell<String> soldOut(String unavailable) {
        return new ListCell<String>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setDisable(!empty && unavailable.equals(item));
            }
        };
    }

    private TreeView<String> tree(TreeItem<String> root) {
        TreeView<String> tree = new TreeView<>(root);
        tree.setPrefHeight(180);
        tree.getSelectionModel().selectedItemProperty().addListener((observable, old, item) -> {
            if (item != null) {
                status.setText("Selected: " + item.getValue() + " at row " + tree.getSelectionModel().getSelectedIndex());
            }
        });
        return tree;
    }

    private static TreeItem<String> node(String value, String... children) {
        TreeItem<String> item = new TreeItem<>(value);
        for (String child : children) {
            item.getChildren().add(new TreeItem<>(child));
        }
        return item;
    }

    /** The root is not shown; names hold the character that separates tree paths. */
    private TreeView<String> folders() {
        TreeItem<String> root = node("hidden root");
        root.setExpanded(true);
        TreeItem<String> devices = node("Input/Output", "Keyboard", "Mouse");
        devices.setGraphic(new Circle(5));
        root.getChildren().add(devices);
        root.getChildren().add(node("and/or", "Either", "Both"));
        TreeView<String> tree = tree(root);
        tree.setShowRoot(false);
        return tree;
    }

    private TreeView<String> duplicates() {
        TreeItem<String> root = node("Reports");
        root.setExpanded(true);
        root.getChildren().add(node("Report", "Draft"));
        root.getChildren().add(node("Report", "Final"));
        return tree(root);
    }

    /** One branch closes itself at once, another one a moment later. */
    private TreeView<String> refusing() {
        TreeItem<String> root = node("Areas");
        root.setExpanded(true);
        TreeItem<String> payroll = node("Payroll", "Salaries");
        payroll.expandedProperty().addListener((observable, was, expanded) -> {
            if (expanded) {
                status.setText("Payroll is locked");
                payroll.setExpanded(false);
            }
        });
        TreeItem<String> audit = node("Audit", "Logs");
        audit.expandedProperty().addListener((observable, was, expanded) -> {
            if (expanded) {
                status.setText("Audit needs a permit");
                Platform.runLater(() -> audit.setExpanded(false));
            }
        });
        root.getChildren().add(payroll);
        root.getChildren().add(audit);
        root.getChildren().add(node("Public", "News"));
        return tree(root);
    }
}
