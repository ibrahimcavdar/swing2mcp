package com.acme.fx;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextArea;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.control.cell.TextFieldTreeCell;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.util.Duration;
import javafx.util.StringConverter;

public class OrderPane extends BorderPane {

    private TreeView<String> treeCategories;
    private ListView<String> lstOrders;
    private TextArea txtDetails;
    private Spinner<Integer> spnQuantity;

    public OrderPane() {
        initComponents();
    }

    private void initComponents() {
        setPadding(new Insets(8));

        TreeItem<String> root = new TreeItem<>("Categories");
        root.setExpanded(true);
        TreeItem<String> electronics = new TreeItem<>("Electronics");
        electronics.getChildren().add(new TreeItem<>("Computers"));
        electronics.getChildren().add(new TreeItem<>("Phones"));
        TreeItem<String> office = new TreeItem<>("Office");
        office.getChildren().add(new TreeItem<>("Stationery"));
        // Children of the archive are loaded only when it is expanded, a little later (as from a server).
        final TreeItem<String> archive = new TreeItem<>("Archive");
        archive.getChildren().add(new TreeItem<>("Loading…"));
        root.getChildren().add(electronics);
        root.getChildren().add(office);
        root.getChildren().add(archive);
        archive.expandedProperty().addListener((observable, was, expanded) -> {
            if (!expanded || archive.getChildren().size() != 1
                    || !"Loading…".equals(archive.getChildren().get(0).getValue())) {
                return;
            }
            PauseTransition pause = new PauseTransition(Duration.millis(400));
            pause.setOnFinished(e -> {
                archive.getChildren().clear();
                for (int year = 2019; year <= 2023; year++) {
                    TreeItem<String> yearNode = new TreeItem<>(String.valueOf(year));
                    yearNode.getChildren().add(new TreeItem<>("Q1"));
                    yearNode.getChildren().add(new TreeItem<>("Q2"));
                    archive.getChildren().add(yearNode);
                }
            });
            pause.play();
        });
        treeCategories = new TreeView<>(root);
        treeCategories.setEditable(true); // a category is renamed in place
        treeCategories.setCellFactory(TextFieldTreeCell.forTreeView());

        lstOrders = new ListView<>(FXCollections.observableArrayList(
                "SP-1001 Ayşe Yılmaz", "SP-1002 Mehmet Demir", "SP-1003 Zeynep Kaya"));
        lstOrders.setPrefHeight(100);
        txtDetails = new TextArea();
        txtDetails.setPrefRowCount(6);
        txtDetails.setEditable(false);
        lstOrders.getSelectionModel().selectedItemProperty().addListener((observable, old, selected) ->
                txtDetails.setText(selected == null ? "" : "Order: " + selected + "\nStatus: Processing"));

        spnQuantity = new Spinner<>(1, 100, 1);
        spnQuantity.setEditable(true);
        revertInvalidInput(spnQuantity);
        HBox quantityRow = new HBox(6, new Label("Quantity:"), spnQuantity);
        quantityRow.setAlignment(Pos.CENTER_LEFT);

        BorderPane right = new BorderPane();
        right.setTop(lstOrders);
        right.setCenter(txtDetails);
        right.setBottom(quantityRow);

        SplitPane split = new SplitPane(treeCategories, right);
        split.setDividerPositions(0.25);
        setCenter(split);
    }

    /** As a JSpinner: text that is no number in range is dropped and the old value shown again. */
    private static void revertInvalidInput(Spinner<Integer> spinner) {
        SpinnerValueFactory.IntegerSpinnerValueFactory factory =
                (SpinnerValueFactory.IntegerSpinnerValueFactory) spinner.getValueFactory();
        factory.setConverter(new StringConverter<Integer>() {
            @Override
            public String toString(Integer value) {
                return String.valueOf(value);
            }

            @Override
            public Integer fromString(String text) {
                try {
                    int value = Integer.parseInt(text.trim());
                    if (value >= factory.getMin() && value <= factory.getMax()) {
                        return value;
                    }
                } catch (NumberFormatException e) {
                    // not a number: fall through
                }
                Platform.runLater(() -> spinner.getEditor().setText(toString(spinner.getValue())));
                return spinner.getValue();
            }
        });
    }
}
