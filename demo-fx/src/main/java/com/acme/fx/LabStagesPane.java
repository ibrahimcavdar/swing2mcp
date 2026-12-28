package com.acme.fx;

import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Further windows: unusual styles, close requests that are refused, a busy cursor.
 *
 * System property demo.iconifyMs: how long "Minimise window" keeps the window minimised, default 10000.
 */
public class LabStagesPane extends VBox {

    private final Label status;
    private boolean exporting;

    public LabStagesPane(Label status) {
        super(10);
        this.status = status;
        setPadding(new Insets(8));
        Button export = new Button("Export (busy cursor)");
        export.setOnAction(e -> export());
        getChildren().addAll(
                new FlowPane(8, 8,
                        Ui.button("Minimise window", this::minimise),
                        Ui.button("Transparent window", () -> plain("Transparent", StageStyle.TRANSPARENT)),
                        Ui.button("Utility window", () -> plain("Utility", StageStyle.UTILITY)),
                        Ui.button("Undecorated window", () -> plain("Undecorated", StageStyle.UNDECORATED)),
                        Ui.button("Untitled window", () -> plain(null, StageStyle.DECORATED)),
                        Ui.button("Off-screen window", this::offScreen)),
                new FlowPane(8, 8,
                        Ui.button("Draft editor", this::refusingEditor),
                        Ui.button("Letter editor", this::askingEditor),
                        Ui.button("Quick actions", this::quickActions)),
                new FlowPane(8, 8, export, Ui.button("Search orders", () ->
                        status.setText(exporting ? "Still exporting" : "Orders searched"))));
    }

    private Stage stage(String title, StageStyle style, VBox content) {
        Stage stage = new Stage(style);
        stage.initOwner(getScene().getWindow());
        if (title != null) {
            stage.setTitle(title);
        }
        content.setPadding(new Insets(12));
        stage.setScene(new Scene(content));
        return stage;
    }

    private void minimise() {
        Window window = getScene().getWindow();
        Stage main = (Stage) window;
        status.setText("Window minimised");
        main.setIconified(true);
        PauseTransition pause = new PauseTransition(Duration.millis(Long.getLong("demo.iconifyMs", 10000L)));
        pause.setOnFinished(e -> {
            main.setIconified(false);
            status.setText("Window restored");
        });
        pause.play();
    }

    private void plain(String title, StageStyle style) {
        String name = title == null ? "Untitled" : title;
        VBox content = new VBox(8, new Label(name + " window"));
        Stage stage = stage(title, style, content);
        content.getChildren().add(Ui.button("Close " + name.toLowerCase(java.util.Locale.ROOT), () -> {
            stage.close();
            status.setText(name + " closed");
        }));
        if (style == StageStyle.TRANSPARENT) {
            content.setStyle("-fx-background-color: rgba(255, 255, 224, 0.9); -fx-background-radius: 16;");
            stage.getScene().setFill(Color.TRANSPARENT);
        } else if (style == StageStyle.UNDECORATED) {
            content.setStyle("-fx-border-color: gray;");
        }
        stage.show();
    }

    private void offScreen() {
        VBox content = new VBox(8, new Label("This window is outside the screen"));
        Stage stage = stage("Off Screen", StageStyle.DECORATED, content);
        content.getChildren().add(Ui.button("Close off-screen", () -> {
            stage.close();
            status.setText("Off screen closed");
        }));
        stage.setX(-4000);
        stage.setY(-4000);
        stage.show();
    }

    /** Refuses to close while there is text that was not saved. */
    private void refusingEditor() {
        TextField text = new TextField();
        VBox content = new VBox(8, Ui.labeled("Draft:", text));
        Stage stage = stage("Draft Editor", StageStyle.DECORATED, content);
        content.getChildren().add(Ui.button("Save draft", () -> {
            status.setText("Draft saved: " + text.getText());
            text.clear();
        }));
        stage.setOnCloseRequest(e -> {
            if (!text.getText().isEmpty()) {
                status.setText("Close refused: unsaved draft");
                e.consume();
            }
        });
        stage.show();
    }

    /** Asks before it closes. */
    private void askingEditor() {
        TextField text = new TextField();
        VBox content = new VBox(8, Ui.labeled("Letter:", text));
        Stage stage = stage("Letter Editor", StageStyle.DECORATED, content);
        stage.setOnCloseRequest(e -> {
            if (!Dialogs.yesNo(stage, javafx.scene.control.Alert.AlertType.CONFIRMATION, "Close Letter",
                    "Close without saving?")) {
                e.consume();
            } else {
                status.setText("Letter closed");
            }
        });
        stage.show();
    }

    /** One button acts when the mouse goes down and closes the window, another one fails there. */
    private void quickActions() {
        VBox content = new VBox(8);
        Stage stage = stage("Quick Actions", StageStyle.DECORATED, content);
        Button close = new Button("Close on press");
        close.setOnMousePressed(e -> {
            status.setText("Closed on press");
            stage.close();
        });
        Button broken = new Button("Fail on press");
        broken.setOnMousePressed(e -> {
            throw new IllegalStateException("Demo failure from a mouse pressed handler");
        });
        broken.setOnAction(e -> status.setText("Fail on press was still clicked"));
        content.getChildren().addAll(close, broken);
        stage.show();
    }

    /** Only the cursor says that the application is busy. */
    private void export() {
        Scene scene = getScene();
        exporting = true;
        scene.setCursor(Cursor.WAIT);
        status.setText("Exporting");
        PauseTransition pause = new PauseTransition(Duration.seconds(3));
        pause.setOnFinished(e -> {
            exporting = false;
            scene.setCursor(null);
            status.setText("Export finished");
        });
        pause.play();
    }
}
