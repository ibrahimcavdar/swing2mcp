package com.acme.fx;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Stage;

/** Drags that are refused, go to another window or stay inside JavaFX; a scroll pane in a scroll pane. */
public class LabGesturesPane extends VBox {

    private final Label status;

    public LabGesturesPane(Label status) {
        super(12);
        this.status = status;
        setPadding(new Insets(8));

        Label parcel = source("Parcel", TransferMode.MOVE);
        Label photo = source("Photo", TransferMode.COPY_OR_MOVE);
        HBox targets = new HBox(12,
                bin("Full bin", TransferMode.MOVE, false),
                bin("Copy only", TransferMode.COPY, true),
                bin("Shelf", TransferMode.MOVE, true));

        // A full press-drag-release gesture: no drag and drop, but other nodes get the mouse.
        Label pen = new Label("Full drag me");
        pen.setStyle("-fx-border-color: steelblue; -fx-padding: 6;");
        pen.setOnDragDetected(e -> {
            pen.startFullDrag();
            e.consume();
        });
        Label board = new Label("Full drag target");
        board.setStyle("-fx-border-color: gray; -fx-padding: 6 30 6 30;");
        board.setOnMouseDragEntered(e -> status.setText("Full drag over the target"));
        board.setOnMouseDragReleased(e -> status.setText("Full drag released on the target"));

        final Popup popup = new Popup();
        VBox popupContent = new VBox(8, source("Popup parcel", TransferMode.MOVE),
                bin("Popup shelf", TransferMode.MOVE, true), Ui.button("Close drag popup", popup::hide));
        popupContent.setStyle("-fx-background-color: lightyellow; -fx-border-color: gray; -fx-padding: 8;");
        popup.getContent().add(popupContent);

        getChildren().addAll(new HBox(12, parcel, photo), targets, new HBox(12, pen, board),
                new HBox(8,
                        Ui.button("Show drag popup", () -> {
                            javafx.geometry.Bounds bounds = targets.localToScreen(targets.getBoundsInLocal());
                            popup.show(getScene().getWindow(), bounds.getMinX(), bounds.getMaxY() + 40);
                        }),
                        Ui.button("Open drop window", this::dropWindow)),
                nested());
    }

    private Label source(String name, TransferMode... modes) {
        Label label = new Label(name);
        label.setStyle("-fx-border-color: steelblue; -fx-padding: 6;");
        label.setOnDragDetected(e -> {
            Dragboard board = label.startDragAndDrop(modes);
            ClipboardContent content = new ClipboardContent();
            content.putString(name);
            board.setContent(content);
            e.consume();
        });
        label.setOnDragDone(e -> {
            if (e.getTransferMode() == null) {
                status.setText(name + " was not moved");
            }
        });
        return label;
    }

    private Label bin(String name, TransferMode mode, boolean takes) {
        Label label = new Label(name);
        label.setStyle("-fx-border-color: gray; -fx-border-style: dashed; -fx-padding: 6 24 6 24;");
        label.setOnDragOver(e -> {
            if (e.getDragboard().hasString() && e.getDragboard().getTransferModes().contains(mode)) {
                e.acceptTransferModes(mode);
            }
            e.consume();
        });
        label.setOnDragDropped(e -> {
            status.setText(takes ? e.getDragboard().getString() + " to " + name + " (" + e.getTransferMode() + ")"
                    : name + " took nothing");
            e.setDropCompleted(takes);
            e.consume();
        });
        return label;
    }

    private void dropWindow() {
        Stage stage = new Stage();
        stage.initOwner(getScene().getWindow());
        stage.setTitle("Drop Window");
        VBox content = new VBox(8, bin("Remote shelf", TransferMode.MOVE, true));
        content.setPadding(new Insets(24));
        stage.setScene(new Scene(content, 220, 100));
        stage.show();
    }

    private Node nested() {
        Pane inner = new Pane();
        inner.setPrefSize(900, 500);
        javafx.scene.control.Button deep = Ui.button("Deep button", () -> status.setText("Deep button clicked"));
        deep.relocate(800, 450);
        inner.getChildren().addAll(new Label("Inner area"), deep);
        ScrollPane innerScroll = new ScrollPane(inner);
        innerScroll.setPrefSize(300, 150);
        Pane outer = new Pane(innerScroll);
        innerScroll.relocate(500, 250);
        outer.setPrefSize(900, 450);
        ScrollPane outerScroll = new ScrollPane(outer);
        outerScroll.setPrefSize(600, 200);
        return outerScroll;
    }
}
