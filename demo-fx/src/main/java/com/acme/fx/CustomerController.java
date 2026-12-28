package com.acme.fx;

import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.input.KeyEvent;

/** Controller of customers.fxml. */
public class CustomerController {

    /** One row of the customer table. */
    public static class Customer {
        final int id;
        final String name;
        final String email;
        final String city;
        final BooleanProperty active;

        Customer(int id, String name, String email, String city, boolean active) {
            this.id = id;
            this.name = name;
            this.email = email;
            this.city = city;
            this.active = new SimpleBooleanProperty(active);
        }
    }

    @FXML private Label lblName;
    @FXML private TextField txtName;
    @FXML private TextField txtEmail;
    @FXML private TextField txtPhone;
    @FXML private ComboBox<String> cmbCity;
    @FXML private CheckBox chkActive;
    @FXML private TextArea txtNotes;
    @FXML private Button btnSave;
    @FXML private Button btnClear;
    @FXML private Button btnDelete;
    @FXML private TableView<Customer> tblCustomers;
    @FXML private TableColumn<Customer, Integer> colId;
    @FXML private TableColumn<Customer, String> colName;
    @FXML private TableColumn<Customer, String> colEmail;
    @FXML private TableColumn<Customer, String> colCity;
    @FXML private TableColumn<Customer, Boolean> colActive;

    private final ObservableList<Customer> customers = FXCollections.observableArrayList();
    private Label lblStatus;
    private int nextId = 4;

    void setStatus(Label lblStatus) {
        this.lblStatus = lblStatus;
    }

    @FXML
    private void initialize() {
        lblName.setLabelFor(txtName);
        cmbCity.getItems().addAll("Ankara", "İstanbul", "İzmir", "Bursa", "Antalya");
        cmbCity.getSelectionModel().select(0);

        // Typical legacy validation: the focus cannot leave an invalid email address.
        txtEmail.focusedProperty().addListener((observable, was, focused) -> {
            // Only when another node took the focus, not when the window lost it.
            if (focused || txtEmail.getScene() == null || txtEmail.getScene().getFocusOwner() == txtEmail) {
                return;
            }
            String email = txtEmail.getText().trim();
            boolean valid = email.length() == 0 || email.indexOf('@') > 0;
            txtEmail.setStyle(valid ? "" : "-fx-control-inner-background: #ffc8c8;");
            if (!valid) {
                Platform.runLater(txtEmail::requestFocus);
            }
        });
        // Typical legacy key filter: only digits get through (setText would bypass it).
        txtPhone.addEventFilter(KeyEvent.KEY_TYPED, e -> {
            String typed = e.getCharacter();
            if (typed.length() > 0 && !Character.isDigit(typed.charAt(0))) {
                e.consume();
            }
        });

        colId.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().id));
        colName.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().name));
        colEmail.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().email));
        colCity.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().city));
        colActive.setCellValueFactory(c -> c.getValue().active);
        colActive.setCellFactory(CheckBoxTableCell.forTableColumn(colActive));

        customers.add(new Customer(1, "Ayşe Yılmaz", "ayse@example.com", "Ankara", true));
        customers.add(new Customer(2, "Mehmet Demir", "mehmet@example.com", "İzmir", true));
        customers.add(new Customer(3, "Zeynep Kaya", "zeynep@example.com", "İstanbul", false));
        tblCustomers.setItems(customers);

        btnSave.setOnAction(e -> saveCustomer());
        btnClear.setOnAction(e -> clearForm());
        btnDelete.setOnAction(e -> deleteSelected());
        tblCustomers.getSelectionModel().selectedItemProperty().addListener(
                (observable, old, selected) -> btnDelete.setDisable(selected == null));

        MenuItem miLoad = new MenuItem("Load into Form");
        miLoad.setOnAction(e -> loadSelected());
        MenuItem miDelete = new MenuItem("Delete...");
        miDelete.setOnAction(e -> deleteSelected());
        tblCustomers.setContextMenu(new ContextMenu(miLoad, miDelete));
        tblCustomers.setOnMouseClicked(e -> {
            if (Rows.doubleClicked(e)) {
                loadSelected();
            }
        });
    }

    private void saveCustomer() {
        String name = txtName.getText().trim();
        String email = txtEmail.getText().trim();
        if (name.length() == 0) {
            Dialogs.message(tblCustomers.getScene().getWindow(), Alert.AlertType.ERROR, "Validation Error",
                    "Full Name must not be empty.");
            return;
        }
        if (email.length() > 0 && email.indexOf('@') < 0) {
            Dialogs.message(tblCustomers.getScene().getWindow(), Alert.AlertType.ERROR, "Validation Error",
                    "Please enter a valid email address.");
            return;
        }
        customers.add(new Customer(nextId++, name, email, cmbCity.getValue(), chkActive.isSelected()));
        lblStatus.setText("Customer saved: " + name);
        clearForm();
    }

    private void loadSelected() {
        Customer customer = tblCustomers.getSelectionModel().getSelectedItem();
        if (customer == null) {
            return;
        }
        txtName.setText(customer.name);
        txtEmail.setText(customer.email);
        cmbCity.setValue(customer.city);
        chkActive.setSelected(customer.active.get());
        lblStatus.setText("Customer loaded: " + txtName.getText());
    }

    private void deleteSelected() {
        Customer customer = tblCustomers.getSelectionModel().getSelectedItem();
        if (customer == null) {
            return;
        }
        if (Dialogs.yesNo(tblCustomers.getScene().getWindow(), Alert.AlertType.WARNING, "Confirm Delete",
                customer.name + ": delete this customer?")) {
            customers.remove(customer);
            lblStatus.setText("Customer deleted: " + customer.name);
        }
    }

    public void clearForm() {
        txtName.setText("");
        txtEmail.setText("");
        txtEmail.setStyle("");
        txtPhone.setText("");
        cmbCity.getSelectionModel().select(0);
        chkActive.setSelected(true);
        txtNotes.setText("");
        txtName.requestFocus();
    }
}
