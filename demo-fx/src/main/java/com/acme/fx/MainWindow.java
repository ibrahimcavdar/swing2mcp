package com.acme.fx;

import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputDialog;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;

public class MainWindow {

    private final Stage stage;
    private TabPane tabs;
    private Tab tabCustomers;
    private Tab tabReports;
    private Tab tabInvoices;
    private CustomerController customerController;
    private InvoicePane invoicePane;
    private Label lblStatus;

    public MainWindow(Stage stage, String userName) {
        this.stage = stage;
        stage.setTitle("ACME Customer Manager 3.2 - " + userName);
        lblStatus = new Label("Ready");
        lblStatus.setPadding(new Insets(2, 6, 2, 6));

        Parent customers;
        try {
            FXMLLoader loader = new FXMLLoader(MainWindow.class.getResource("customers.fxml"));
            customers = loader.load();
            customerController = loader.getController();
            customerController.setStatus(lblStatus);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        invoicePane = new InvoicePane();

        tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabCustomers = new Tab("Customers", customers);
        Tab tabOrders = new Tab("Orders", new OrderPane());
        tabReports = new Tab("Reports", new ReportPane());
        tabInvoices = new Tab("Invoices", invoicePane);
        Tab tabPlanner = new Tab("Planner", new PlannerPane(lblStatus));
        Tab tabLab = new Tab("FX Lab", new FxLabPane(lblStatus));
        tabs.getTabs().addAll(tabCustomers, tabOrders, tabReports, tabInvoices, tabPlanner, tabLab);

        BorderPane root = new BorderPane();
        root.setTop(createMenuBar());
        root.setCenter(tabs);
        root.setBottom(lblStatus);
        stage.setScene(new Scene(root, 900, 660));
        stage.setOnHidden(e -> {
            Platform.exit();
            System.exit(0);
        });
    }

    private MenuBar createMenuBar() {
        Menu mnuFile = new Menu("_File");
        MenuItem miNewCustomer = new MenuItem("New Customer");
        miNewCustomer.setAccelerator(KeyCombination.keyCombination("Ctrl+N"));
        miNewCustomer.setOnAction(e -> {
            tabs.getSelectionModel().select(tabCustomers);
            customerController.clearForm();
        });
        MenuItem miImport = new MenuItem("Import Customers...");
        miImport.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Import Customers");
            File file = chooser.showOpenDialog(stage);
            if (file != null) {
                lblStatus.setText("Import file: " + file.getAbsolutePath() + (file.exists() ? "" : " (not found)"));
            } else {
                lblStatus.setText("Import cancelled");
            }
        });
        MenuItem miAttach = new MenuItem("Attach File...");
        miAttach.setOnAction(e -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Attach a File");
            File file = chooser.showOpenDialog(stage);
            lblStatus.setText(file == null ? "No file attached" : "Attached: " + file.getName());
        });
        MenuItem miGoTo = new MenuItem("Go to Invoice...");
        miGoTo.setAccelerator(KeyCombination.keyCombination("Ctrl+G"));
        miGoTo.setOnAction(e -> {
            TextInputDialog dialog = new TextInputDialog();
            dialog.initOwner(stage);
            dialog.setTitle("Go to Invoice");
            dialog.setHeaderText(null);
            dialog.setContentText("Invoice number:");
            Optional<String> number = dialog.showAndWait();
            if (number.isPresent()) {
                String value = number.get().trim();
                tabs.getSelectionModel().select(tabInvoices);
                lblStatus.setText(invoicePane.select(value) ? "Invoice " + value : "No invoice " + value);
            }
        });
        MenuItem miExit = new MenuItem("Exit");
        miExit.setOnAction(e -> {
            if (Dialogs.yesNo(stage, Alert.AlertType.CONFIRMATION, "Exit", "Do you want to exit the application?")) {
                Platform.exit();
                System.exit(0);
            }
        });
        mnuFile.getItems().addAll(miNewCustomer, miImport, miAttach, miGoTo, new SeparatorMenuItem(), miExit);

        Menu mnuReports = new Menu("Reports");
        MenuItem miMonthly = new MenuItem("Monthly Sales Report");
        miMonthly.setOnAction(e -> tabs.getSelectionModel().select(tabReports));
        MenuItem miExport = new MenuItem("Export to Excel");
        miExport.setDisable(true);
        miExport.setOnAction(e -> lblStatus.setText("Exported invoices to Excel"));
        // Typical legacy pattern: items are enabled when the menu opens, depending on the screen.
        mnuReports.setOnShowing(e -> miExport.setDisable(tabs.getSelectionModel().getSelectedItem() != tabInvoices));
        mnuReports.getItems().addAll(miMonthly, miExport);

        Menu mnuHelp = new Menu("Help");
        MenuItem miAbout = new MenuItem("About");
        miAbout.setOnAction(e -> Dialogs.message(stage, Alert.AlertType.INFORMATION, "About",
                "ACME Customer Manager 3.2\n(c) 2009 ACME"));
        mnuHelp.getItems().add(miAbout);

        return new MenuBar(mnuFile, mnuReports, mnuHelp);
    }
}
