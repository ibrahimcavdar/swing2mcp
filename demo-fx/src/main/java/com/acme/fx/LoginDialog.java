package com.acme.fx;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

/** Modal login dialog. Demo credentials: admin / admin. */
public class LoginDialog extends Stage {

    private TextField txtUser;
    private PasswordField txtPassword;
    private Button btnLogin;
    private Button btnCancel;
    private boolean authenticated;

    public LoginDialog() {
        setTitle("Login");
        initModality(Modality.APPLICATION_MODAL);
        setResizable(false);
        initComponents();
    }

    private void initComponents() {
        GridPane form = new GridPane();
        form.setPadding(new Insets(12));
        form.setHgap(8);
        form.setVgap(8);

        Label lblUser = new Label("User name:");
        txtUser = new TextField();
        txtUser.setPrefColumnCount(16);
        lblUser.setLabelFor(txtUser);
        form.addRow(0, lblUser, txtUser);

        // Intentionally no setLabelFor: the name must be inferred from the layout.
        Label lblPassword = new Label("Password:");
        txtPassword = new PasswordField();
        txtPassword.setPrefColumnCount(16);
        form.addRow(1, lblPassword, txtPassword);

        btnLogin = new Button("Log In");
        btnCancel = new Button("Cancel");
        HBox buttons = new HBox(6, btnLogin, btnCancel);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        form.add(buttons, 0, 2, 2, 1);

        btnLogin.setOnAction(e -> doLogin());
        btnCancel.setOnAction(e -> close());
        txtPassword.setOnAction(e -> {
            doLogin();
            e.consume();
        });
        btnLogin.setDefaultButton(true);
        setScene(new Scene(form));
    }

    private void doLogin() {
        String user = txtUser.getText().trim();
        String password = txtPassword.getText();
        if ("admin".equals(user) && "admin".equals(password)) {
            authenticated = true;
            close();
        } else {
            Dialogs.message(this, Alert.AlertType.ERROR, "Login Error", "Wrong user name or password.");
            txtPassword.setText("");
        }
    }

    public boolean isAuthenticated() {
        return authenticated;
    }

    public String getUserName() {
        return txtUser.getText().trim();
    }
}
