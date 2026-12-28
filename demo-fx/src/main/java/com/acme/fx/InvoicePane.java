package com.acme.fx;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.layout.BorderPane;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Function;

/** A long, sortable table whose cells are formatted by cell factories. */
public class InvoicePane extends BorderPane {

    private static final String[] CUSTOMERS = {"Ayşe Yılmaz", "Mehmet Demir", "Zeynep Kaya", "Ali Çelik", "Elif Şahin"};

    static class Invoice {
        final int number;
        final String customer;
        final LocalDate date;
        final double amount;
        final BooleanProperty paid;

        Invoice(int number, String customer, LocalDate date, double amount, boolean paid) {
            this.number = number;
            this.customer = customer;
            this.date = date;
            this.amount = amount;
            this.paid = new SimpleBooleanProperty(paid);
        }
    }

    private TableView<Invoice> tblInvoices;
    private final NumberFormat money = NumberFormat.getNumberInstance(new Locale("tr", "TR"));

    public InvoicePane() {
        initComponents();
    }

    private void initComponents() {
        setPadding(new Insets(8));
        money.setMinimumFractionDigits(2);
        money.setMaximumFractionDigits(2);
        final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy");

        ObservableList<Invoice> invoices = FXCollections.observableArrayList();
        LocalDate day = LocalDate.of(2024, 1, 2);
        for (int i = 1; i <= 120; i++) {
            double amount = 100 + (i * 7919 % 50000) / 10.0;
            invoices.add(new Invoice(1000 + i, CUSTOMERS[i % CUSTOMERS.length], day, amount, i % 3 != 0));
            day = day.plusDays(3);
        }

        tblInvoices = new TableView<>();
        TableColumn<Invoice, Integer> colNo = column("No", invoice -> invoice.number, 80);
        TableColumn<Invoice, String> colCustomer = column("Customer", invoice -> invoice.customer, 260);
        TableColumn<Invoice, LocalDate> colDate = column("Date", invoice -> invoice.date, 140);
        colDate.setCellFactory(c -> formatted(dateFormat::format, ""));
        TableColumn<Invoice, Double> colAmount = column("Amount", invoice -> invoice.amount, 140);
        colAmount.setCellFactory(c -> formatted(value -> money.format(value) + " TL", "-fx-alignment: CENTER-RIGHT;"));
        TableColumn<Invoice, Boolean> colPaid = new TableColumn<>("Paid");
        colPaid.setCellValueFactory(c -> c.getValue().paid);
        colPaid.setCellFactory(CheckBoxTableCell.forTableColumn(colPaid));
        tblInvoices.getColumns().add(colNo);
        tblInvoices.getColumns().add(colCustomer);
        tblInvoices.getColumns().add(colDate);
        tblInvoices.getColumns().add(colAmount);
        tblInvoices.getColumns().add(colPaid);
        SortedList<Invoice> sorted = new SortedList<>(invoices);
        sorted.comparatorProperty().bind(tblInvoices.comparatorProperty());
        tblInvoices.setItems(sorted);

        tblInvoices.setOnMouseClicked(e -> {
            Invoice invoice = tblInvoices.getSelectionModel().getSelectedItem();
            if (Rows.doubleClicked(e) && invoice != null) {
                Dialogs.message(getScene().getWindow(), Alert.AlertType.INFORMATION, "Invoice Details",
                        "Invoice " + invoice.number + "\nCustomer: " + invoice.customer
                                + "\nAmount: " + money.format(invoice.amount) + " TL");
            }
        });

        setTop(new Label("Double-click an invoice to see its details."));
        setCenter(tblInvoices);
    }

    private static <T> TableColumn<Invoice, T> column(String title, Function<Invoice, T> value, double width) {
        TableColumn<Invoice, T> column = new TableColumn<>(title);
        column.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(value.apply(c.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    private static <T> TableCell<Invoice, T> formatted(Function<T, String> format, String style) {
        TableCell<Invoice, T> cell = new TableCell<Invoice, T>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : format.apply(item));
            }
        };
        cell.setStyle(style);
        return cell;
    }

    /** Selects the invoice with this number; false if there is none. */
    public boolean select(String number) {
        for (int row = 0; row < tblInvoices.getItems().size(); row++) {
            if (String.valueOf(tblInvoices.getItems().get(row).number).equals(number)) {
                tblInvoices.getSelectionModel().clearAndSelect(row);
                tblInvoices.scrollTo(row);
                return true;
            }
        }
        return false;
    }
}
