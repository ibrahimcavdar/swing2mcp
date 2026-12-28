package com.acme.fx;

import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.print.PrinterJob;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Window;

import java.io.File;
import java.util.Optional;

/** The dialogs that are not a plain message or question. */
public class LabDialogsPane extends VBox {

    private final Label status;

    public LabDialogsPane(Label status) {
        super(10);
        this.status = status;
        setPadding(new Insets(8));
        getChildren().addAll(
                new FlowPane(8, 8,
                        Ui.button("Choose priority...", this::choice),
                        Ui.button("Drafts...", this::customButtons),
                        Ui.button("Save changes...", this::twoOk),
                        Ui.button("Licence...", this::noCancel),
                        Ui.button("Enter code...", this::vetoedOk),
                        Ui.button("New folder...", this::disabledOk),
                        Ui.button("Connect...", this::connect)),
                new FlowPane(8, 8,
                        Ui.button("Show error details...", this::expandable),
                        Ui.button("Show notice", () -> notice("Notice", "The report is ready.")),
                        Ui.button("Show two notices", () -> {
                            notice("First notice", "Backup finished.");
                            notice("Second notice", "Update available.");
                        }),
                        Ui.button("Nested questions...", this::nested)),
                new FlowPane(8, 8,
                        Ui.button("Choose folder...", this::folder),
                        Ui.button("Print...", this::print)));
    }

    private Window window() {
        return getScene().getWindow();
    }

    private <T> T owned(T dialog, String title) {
        Dialog<?> d = (Dialog<?>) dialog;
        d.initOwner(window());
        d.setTitle(title);
        return dialog;
    }

    private void choice() {
        ChoiceDialog<String> dialog = owned(new ChoiceDialog<>("Normal", "Low", "Normal", "High"), "Priority");
        dialog.setHeaderText(null);
        dialog.setContentText("Priority:");
        status.setText(dialog.showAndWait().map(p -> "Priority chosen: " + p).orElse("Priority unchanged"));
    }

    private void customButtons() {
        ButtonType discard = new ButtonType("Discard all");
        ButtonType keep = new ButtonType("Keep drafts");
        Alert alert = owned(new Alert(Alert.AlertType.CONFIRMATION, "There are 3 drafts.",
                discard, keep, ButtonType.CANCEL), "Drafts");
        status.setText("Drafts: " + answer(alert.showAndWait()));
    }

    private void twoOk() {
        ButtonType save = new ButtonType("Save", ButtonData.OK_DONE);
        ButtonType copy = new ButtonType("Save as copy", ButtonData.OK_DONE);
        Alert alert = owned(new Alert(Alert.AlertType.CONFIRMATION, "Keep your changes?",
                save, copy, ButtonType.CANCEL), "Save Changes");
        status.setText("Save changes: " + answer(alert.showAndWait()));
    }

    /** No button cancels: neither Escape nor the close box of the window closes it. */
    private void noCancel() {
        ButtonType accept = new ButtonType("Accept", ButtonData.YES);
        ButtonType review = new ButtonType("Review later", ButtonData.OTHER);
        Alert alert = owned(new Alert(Alert.AlertType.WARNING, "Do you accept the licence?", accept, review),
                "Licence");
        status.setText("Licence: " + answer(alert.showAndWait()));
    }

    private static String answer(Optional<ButtonType> button) {
        return button.map(ButtonType::getText).orElse("closed");
    }

    /** OK stays open until the code is right. */
    private void vetoedOk() {
        Dialog<String> dialog = owned(new Dialog<String>(), "Enter Code");
        TextField code = new TextField();
        Label error = new Label("The code is 1234.");
        dialog.getDialogPane().setContent(new VBox(6, Ui.labeled("Code:", code), error));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Node ok = dialog.getDialogPane().lookupButton(ButtonType.OK);
        ok.addEventFilter(ActionEvent.ACTION, e -> {
            if (!"1234".equals(code.getText())) {
                error.setText("Wrong code: " + code.getText());
                e.consume();
            }
        });
        dialog.setResultConverter(button -> button == ButtonType.OK ? code.getText() : null);
        status.setText(dialog.showAndWait().map(c -> "Code accepted").orElse("Code cancelled"));
    }

    private void disabledOk() {
        Dialog<String> dialog = owned(new Dialog<String>(), "New Folder");
        TextField name = new TextField();
        dialog.getDialogPane().setContent(Ui.labeled("Folder name:", name));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Node ok = dialog.getDialogPane().lookupButton(ButtonType.OK);
        ok.setDisable(true);
        name.textProperty().addListener((observable, old, text) -> ok.setDisable(text.trim().isEmpty()));
        dialog.setResultConverter(button -> button == ButtonType.OK ? name.getText() : null);
        status.setText(dialog.showAndWait().map(n -> "Folder " + n).orElse("No folder"));
    }

    /** A dialog with its own content and a header. */
    private void connect() {
        Dialog<String> dialog = owned(new Dialog<String>(), "Connect");
        dialog.setHeaderText("Connect to the server");
        TextField server = new TextField("localhost");
        TextField user = new TextField();
        PasswordField password = new PasswordField();
        GridPane form = new GridPane();
        form.setHgap(8);
        form.setVgap(6);
        form.addRow(0, new Label("Server:"), server);
        form.addRow(1, new Label("User:"), user);
        form.addRow(2, new Label("Password:"), password);
        dialog.getDialogPane().setContent(form);
        ButtonType connect = new ButtonType("Connect", ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(connect, ButtonType.CANCEL);
        dialog.setResultConverter(button -> button == connect ? user.getText() + "@" + server.getText() : null);
        status.setText(dialog.showAndWait().map(a -> "Connected: " + a).orElse("Not connected"));
    }

    private void expandable() {
        Alert alert = owned(new Alert(Alert.AlertType.ERROR), "Export Failed");
        alert.setHeaderText("The export failed");
        alert.setContentText("The file could not be written.");
        TextArea details = new TextArea("java.io.IOException: Access is denied\n\tat com.acme.fx.Export.write");
        details.setEditable(false);
        alert.getDialogPane().setExpandableContent(details);
        alert.showAndWait();
        status.setText("Export error closed");
    }

    /** Not modal, and the code does not wait for it. */
    private void notice(String title, String text) {
        Alert alert = owned(new Alert(Alert.AlertType.INFORMATION, text), title);
        alert.setHeaderText(null);
        alert.initModality(Modality.NONE);
        alert.setOnHidden(e -> status.setText(title + " closed"));
        alert.show();
    }

    private void nested() {
        ButtonType more = new ButtonType("Explain");
        Alert first = owned(new Alert(Alert.AlertType.CONFIRMATION, "Delete the archive?",
                more, ButtonType.YES, ButtonType.NO), "Delete Archive");
        first.getDialogPane().lookupButton(more).addEventFilter(ActionEvent.ACTION, e -> {
            Alert second = new Alert(Alert.AlertType.INFORMATION, "The archive holds 5 years of orders.");
            second.initOwner(first.getDialogPane().getScene().getWindow());
            second.setTitle("Explanation");
            second.showAndWait();
            e.consume();
        });
        status.setText("Delete archive: " + answer(first.showAndWait()));
    }

    private void folder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Choose a Folder");
        File folder = chooser.showDialog(window());
        status.setText(folder == null ? "No folder chosen" : "Folder: " + folder.getName());
    }

    private void print() {
        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            status.setText("No printer");
            return;
        }
        boolean chosen = job.showPrintDialog(window());
        job.cancelJob(); // nothing is printed
        status.setText(chosen ? "Print confirmed" : "Print cancelled");
    }
}
