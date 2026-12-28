package com.acme.fx;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Popup;
import javafx.stage.Stage;

import java.io.File;

/** Dialogs, further windows, popups, naming and keyboard shortcuts. */
public class LabWindowsPane extends VBox {

    private final Label status;
    private Button btnBlock;
    private Button btnThrow;
    private Button btnConfirm;
    private Button btnRename;
    private Button btnDetails;
    private Button btnWindowModal;
    private Button btnSecondWindow;
    private Button btnPopup;
    private Button btnTooltip;
    private Button btnFile;
    private Button btnIcon;
    private Button btnValidate;
    private TextField txtNickname;

    public LabWindowsPane(Label status) {
        super(10);
        this.status = status;
        setPadding(new Insets(8));

        btnBlock = button("Block 3 seconds", () -> {
            try {
                Thread.sleep(3000); // on the FX thread, on purpose
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            status.setText("Unblocked after 3 seconds");
        });
        btnThrow = button("Throw exception", () -> {
            status.setText("Throwing an exception");
            throw new IllegalStateException("Demo failure from the Throw exception button");
        });

        btnConfirm = button("Confirm...", () -> status.setText(
                Dialogs.yesNo(window(), Alert.AlertType.CONFIRMATION, "Please Confirm", "Do you want to continue?")
                        ? "Confirmed: yes" : "Confirmed: no"));
        btnRename = button("Rename...", () -> {
            TextInputDialog dialog = new TextInputDialog("Untitled");
            dialog.initOwner(window());
            dialog.setTitle("Rename");
            dialog.setHeaderText(null);
            dialog.setContentText("New name:");
            status.setText(dialog.showAndWait().map(name -> "Renamed to " + name).orElse("Rename cancelled"));
        });
        btnDetails = button("Open details...", () -> showForm("Details", Modality.APPLICATION_MODAL, true));
        btnWindowModal = button("Open window modal...", () -> showForm("Window Modal", Modality.WINDOW_MODAL, false));
        btnSecondWindow = button("Open second window", () -> showForm("Second Window", Modality.NONE, false));

        final Popup popup = new Popup();
        popup.setAutoHide(true);
        Button btnPopupClose = button("Close popup", () -> {
            popup.hide();
            status.setText("Popup closed");
        });
        VBox popupContent = new VBox(6, new Label("This is a popup"), btnPopupClose);
        popupContent.setStyle("-fx-background-color: lightyellow; -fx-border-color: gray; -fx-padding: 8;");
        popup.getContent().add(popupContent);
        btnPopup = button("Show popup", () -> {
            javafx.geometry.Bounds bounds = btnPopup.localToScreen(btnPopup.getBoundsInLocal());
            popup.show(window(), bounds.getMinX(), bounds.getMaxY());
            status.setText("Popup shown");
        });

        btnTooltip = button("Hover me", () -> status.setText("Hover me clicked"));
        btnTooltip.setTooltip(new Tooltip("Saves a draft of the report"));
        btnFile = button("Choose file...", () -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Choose a File");
            File file = chooser.showOpenDialog(window());
            status.setText(file == null ? "No file chosen" : "File: " + file.getName());
        });

        // An icon only: the only name is the accessible text.
        btnIcon = button("", () -> status.setText("List refreshed"));
        SVGPath icon = new SVGPath();
        icon.setContent("M2 8 A6 6 0 1 1 8 14 L8 12 A4 4 0 1 0 4 8 L6 8 L3 11 L0 8 Z");
        btnIcon.setGraphic(icon);
        btnIcon.setAccessibleText("Refresh list");

        btnValidate = button("_Validate", () -> status.setText("Validated"));
        Label lblShortcut = new Label("Ctrl+Shift+R resets the lab; Alt+V validates.");

        Label lblNickname = new Label("Nickname:");
        txtNickname = new TextField();
        lblNickname.setLabelFor(txtNickname);
        txtNickname.setOnAction(e -> status.setText("Nickname: " + txtNickname.getText()));
        HBox nickname = new HBox(6, lblNickname, txtNickname);
        nickname.setAlignment(Pos.CENTER_LEFT);

        Label lblMenu = new Label("Right-click here for options");
        lblMenu.setStyle("-fx-border-color: gray; -fx-padding: 6;");
        MenuItem miPin = new MenuItem("Pin");
        miPin.setOnAction(e -> status.setText("Pinned"));
        ContextMenu menu = new ContextMenu(miPin);
        lblMenu.setOnContextMenuRequested(e -> menu.show(lblMenu, e.getScreenX(), e.getScreenY()));

        // The same button text twice, told apart only by what they are in.
        TitledPane shipping = new TitledPane("Shipping", button("Apply", () -> status.setText("Shipping applied")));
        TitledPane billing = new TitledPane("Billing", button("Apply", () -> status.setText("Billing applied")));
        shipping.setCollapsible(false);
        billing.setCollapsible(false);

        getChildren().addAll(
                new FlowPane(8, 8, btnBlock, btnThrow, btnConfirm, btnRename, btnDetails, btnWindowModal,
                        btnSecondWindow),
                new FlowPane(8, 8, btnPopup, btnTooltip, btnFile, btnIcon, btnValidate),
                lblShortcut, nickname, lblMenu, new HBox(8, shipping, billing));

        sceneProperty().addListener((observable, old, scene) -> {
            if (scene != null) {
                scene.getAccelerators().put(KeyCombination.keyCombination("Ctrl+Shift+R"), () -> {
                    txtNickname.clear();
                    status.setText("Lab reset");
                });
            }
        });
    }

    private static Button button(String text, Runnable action) {
        Button button = new Button(text);
        button.setOnAction(e -> action.run());
        return button;
    }

    private javafx.stage.Window window() {
        return getScene().getWindow();
    }

    private void showForm(String title, Modality modality, boolean wait) {
        Stage stage = new Stage();
        stage.setTitle(title);
        stage.initOwner(window());
        stage.initModality(modality);
        TextField txtValue = new TextField();
        Button ok = button("OK", () -> {
            status.setText(title + ": " + txtValue.getText());
            stage.close();
        });
        Button cancel = button("Cancel", () -> {
            status.setText(title + " cancelled");
            stage.close();
        });
        ok.setDefaultButton(true);
        cancel.setCancelButton(true);
        VBox content = new VBox(8, new Label("Value:"), txtValue, new HBox(6, ok, cancel));
        content.setPadding(new Insets(12));
        stage.setScene(new Scene(content, 260, 130));
        if (wait) {
            stage.showAndWait();
        } else {
            stage.show();
        }
    }
}
