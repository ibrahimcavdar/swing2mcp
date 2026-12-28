package com.acme.fx;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TablePosition;
import javafx.scene.control.TableView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.time.LocalDate;
import java.util.function.Function;

/** Tables that are harder to read: many rows, hidden and nested columns, cells of their own making. */
public class LabGridsPane extends GridPane {

    static class Stock {
        final int id;
        final LocalDate checked;
        final StringProperty note;

        Stock(int id) {
            this.id = id;
            // Old records have no date, which one cell factory does not expect.
            this.checked = id > 40 ? null : LocalDate.of(2000 + id % 20, 1, 1);
            this.note = new SimpleStringProperty("Shelf " + id % 7);
        }
    }

    private final Label status;
    private int cellListeners;

    public LabGridsPane(Label status) {
        this.status = status;
        setPadding(new Insets(8));
        setHgap(8);
        setVgap(8);
        add(Ui.labeled("Ledger (100000 rows):", bigTable()), 0, 0);
        add(cellTable(), 1, 0);
        add(columnTable(), 0, 1);
        add(Ui.labeled("Shipments:", emptyTable()), 1, 1);
        add(stockTable(), 0, 2, 2, 1);
        for (int i = 0; i < 2; i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(50);
            getColumnConstraints().add(column);
        }
    }

    private static <S> TableColumn<S, String> column(String title, Function<S, String> value) {
        TableColumn<S, String> column = new TableColumn<>(title);
        column.setCellValueFactory(c -> new ReadOnlyStringWrapper(value.apply(c.getValue())));
        return column;
    }

    private TableView<Integer> bigTable() {
        Integer[] numbers = new Integer[100000];
        for (int i = 0; i < numbers.length; i++) {
            numbers[i] = i + 1;
        }
        TableView<Integer> table = new TableView<>(FXCollections.observableArrayList(numbers));
        table.getColumns().add(LabGridsPane.<Integer>column("Entry", n -> "Entry " + n));
        table.getColumns().add(LabGridsPane.<Integer>column("Amount", n -> String.valueOf(n * 31 % 1000)));
        table.getSelectionModel().selectedItemProperty().addListener((observable, old, n) ->
                status.setText("Ledger entry " + n));
        table.setPrefHeight(120);
        return table;
    }

    /** Single cells are selected, not rows. */
    private VBox cellTable() {
        ObservableList<Integer> weeks = FXCollections.observableArrayList();
        for (int i = 1; i <= 12; i++) {
            weeks.add(i);
        }
        TableView<Integer> table = new TableView<>(weeks);
        table.getColumns().add(LabGridsPane.<Integer>column("Week", n -> "Week " + n));
        for (String day : new String[]{"Mon", "Tue", "Wed"}) {
            table.getColumns().add(LabGridsPane.<Integer>column(day, n -> day + " " + n));
        }
        table.getSelectionModel().setCellSelectionEnabled(true);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        @SuppressWarnings("rawtypes")
        ObservableList<TablePosition> cells = table.getSelectionModel().getSelectedCells();
        cells.addListener((ListChangeListener<TablePosition>) change -> {
            StringBuilder text = new StringBuilder("Cells selected:");
            for (TablePosition<?, ?> cell : cells) {
                if (cell.getTableColumn() != null) {
                    text.append(' ').append(cell.getRow()).append(':').append(cell.getTableColumn().getText());
                }
            }
            status.setText(text.toString());
        });
        table.setPrefHeight(120);
        return Ui.labeled("Schedule:", table);
    }

    private VBox columnTable() {
        TableView<Integer> table = new TableView<>(FXCollections.observableArrayList(1, 2, 3));
        TableColumn<Integer, String> name = column("Name", n -> "Branch " + n);
        TableColumn<Integer, String> street = column("Street", n -> n + " Main Street");
        TableColumn<Integer, String> city = column("City", n -> n == 1 ? "Ankara" : "Bursa");
        TableColumn<Integer, String> address = new TableColumn<>("Address");
        address.getColumns().add(street);
        address.getColumns().add(city);
        TableColumn<Integer, String> code = column("Internal code", n -> "X-" + n);
        code.setVisible(false);
        table.getColumns().add(name);
        table.getColumns().add(address);
        table.getColumns().add(code);
        // A header that is a graphic only.
        TableColumn<Integer, String> flag = column("", n -> n == 2 ? "yes" : "no");
        flag.setGraphic(new Label("Open?"));
        table.getColumns().add(flag);
        table.setPrefHeight(120);
        HBox buttons = new HBox(6,
                Ui.button("Move address first", () -> {
                    table.getColumns().remove(address);
                    table.getColumns().add(0, address);
                    status.setText("Columns moved");
                }),
                Ui.button("Show or hide code", () -> {
                    code.setVisible(!code.isVisible());
                    status.setText("Code column " + (code.isVisible() ? "shown" : "hidden"));
                }));
        VBox box = Ui.labeled("Branches:", table);
        box.getChildren().add(buttons);
        return box;
    }

    private TableView<Integer> emptyTable() {
        TableView<Integer> table = new TableView<>();
        table.getColumns().add(LabGridsPane.<Integer>column("Shipment", String::valueOf));
        table.setPlaceholder(new Label("No shipments today"));
        table.setPrefHeight(120);
        return table;
    }

    /** Cell factories the way applications write them, with their assumptions. */
    private VBox stockTable() {
        ObservableList<Stock> items = FXCollections.observableArrayList();
        for (int i = 1; i <= 60; i++) {
            items.add(new Stock(i));
        }
        TableView<Stock> table = new TableView<>(items);
        table.setPrefHeight(150);

        // Reads its row: needs a cell that is in a table row.
        TableColumn<Stock, Integer> code = new TableColumn<>("Code");
        code.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().id));
        code.setCellFactory(c -> new TableCell<Stock, Integer>() {
            @Override
            protected void updateItem(Integer id, boolean empty) {
                super.updateItem(id, empty);
                if (empty) {
                    setText(null);
                } else {
                    Stock stock = (Stock) getTableRow().getItem();
                    setText("ST-" + id + (stock != null && stock.checked == null ? " (old)" : ""));
                }
            }
        });
        // Only a graphic, with the text in labels inside it.
        TableColumn<Stock, Integer> count = new TableColumn<>("Count");
        count.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().id * 13 % 50));
        count.setCellFactory(c -> new TableCell<Stock, Integer>() {
            @Override
            protected void updateItem(Integer value, boolean empty) {
                super.updateItem(value, empty);
                setGraphic(empty ? null : new HBox(4, new Label(String.valueOf(value)), new Label("pcs")));
            }
        });
        // Only a graphic without any text.
        TableColumn<Stock, Integer> level = new TableColumn<>("Level");
        level.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().id * 13 % 50));
        level.setCellFactory(c -> new TableCell<Stock, Integer>() {
            @Override
            protected void updateItem(Integer value, boolean empty) {
                super.updateItem(value, empty);
                setGraphic(empty ? null : new Rectangle(value, 8, value < 10 ? Color.TOMATO : Color.SEAGREEN));
            }
        });
        // Fails for records without a date (rows 41 and up).
        TableColumn<Stock, Integer> year = new TableColumn<>("Year");
        year.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().id));
        year.setCellFactory(c -> new TableCell<Stock, Integer>() {
            @Override
            protected void updateItem(Integer id, boolean empty) {
                super.updateItem(id, empty);
                setText(empty ? null : String.valueOf(items.get(id - 1).checked.getYear()));
            }
        });
        // Its value factory fails for one row.
        TableColumn<Stock, String> supplier = column("Supplier", s -> {
            if (s.id == 45) {
                throw new IllegalStateException("No supplier for stock 45");
            }
            return "Supplier " + s.id % 5;
        });
        // Its cells listen to the model for as long as they show it.
        TableColumn<Stock, Stock> note = new TableColumn<>("Note");
        note.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue()));
        note.setCellFactory(c -> new TableCell<Stock, Stock>() {
            private final ChangeListener<String> listener = (observable, old, text) -> setText(text);
            private Stock watched;

            @Override
            protected void updateItem(Stock stock, boolean empty) {
                super.updateItem(stock, empty);
                if (watched != null) {
                    watched.note.removeListener(listener);
                    cellListeners--;
                }
                watched = empty ? null : stock;
                if (watched != null) {
                    watched.note.addListener(listener);
                    cellListeners++;
                }
                setText(watched == null ? null : watched.note.get());
            }
        });
        // A width of its own: Java 8 would otherwise size the column with a cell that has no row.
        code.setPrefWidth(90);
        table.getColumns().add(code);
        table.getColumns().add(count);
        table.getColumns().add(level);
        table.getColumns().add(year);
        table.getColumns().add(supplier);
        table.getColumns().add(note);
        VBox box = Ui.labeled("Stock:", table);
        box.getChildren().add(Ui.button("Count cell listeners",
                () -> status.setText("Cell listeners: " + cellListeners)));
        return box;
    }
}
