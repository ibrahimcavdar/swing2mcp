package com.acme.fx;

import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

/** What gets in the way of a click: overlays, disabled groups, scrolling, transforms, drags. */
public class LabTrickyPane extends ScrollPane {

    private final Label status;
    private Button btnCovered;
    private Button btnUnderGlass;
    private Button btnLoad;
    private StackPane busyOverlay;
    private VBox grpDisabled;
    private Label lblChip;
    private Label lblBin;
    private Rectangle rctSquare;
    private Button btnTilted;
    private Button btnInSubScene;
    private Button btnBottom;
    private Button btnFarRight;
    private double grabX;
    private double grabY;

    public LabTrickyPane(Label status) {
        this.status = status;
        VBox content = new VBox(12);
        content.setPadding(new Insets(8));

        // A transparent pane on top takes the mouse.
        btnCovered = button("Covered button", "Covered button clicked");
        Pane cover = new Pane();
        cover.setOnMouseClicked(e -> status.setText("The overlay was clicked"));
        StackPane covered = new StackPane(btnCovered, cover);

        // A mouse-transparent pane on top lets the mouse through.
        btnUnderGlass = button("Under glass", "Under glass clicked");
        Pane glass = new Pane();
        glass.setStyle("-fx-background-color: rgba(0, 120, 255, 0.15);");
        glass.setMouseTransparent(true);
        StackPane underGlass = new StackPane(btnUnderGlass, glass);

        // A "busy" layer that appears while something loads.
        btnLoad = new Button("Load data");
        TextField txtFilter = new TextField();
        txtFilter.setPromptText("Filter");
        Button btnSearch = button("Search", "Searched");
        HBox form = new HBox(8, btnLoad, txtFilter, btnSearch);
        form.setPadding(new Insets(8));
        ProgressIndicator indicator = new ProgressIndicator();
        indicator.setMaxSize(30, 30);
        busyOverlay = new StackPane(indicator);
        busyOverlay.setStyle("-fx-background-color: rgba(255, 255, 255, 0.7);");
        busyOverlay.setVisible(false);
        btnLoad.setOnAction(e -> {
            status.setText("Loading data");
            busyOverlay.setVisible(true);
            PauseTransition pause = new PauseTransition(Duration.seconds(2));
            pause.setOnFinished(done -> {
                busyOverlay.setVisible(false);
                status.setText("Data loaded");
            });
            pause.play();
        });
        StackPane busy = new StackPane(form, busyOverlay);

        grpDisabled = new VBox(4, new Label("Disabled group:"), new TextField(),
                button("Inside disabled group", "Inside disabled group clicked"));
        grpDisabled.setDisable(true);
        CheckBox chkEnable = new CheckBox("Enable group");
        chkEnable.setOnAction(e -> {
            grpDisabled.setDisable(!chkEnable.isSelected());
            status.setText("Group " + (chkEnable.isSelected() ? "enabled" : "disabled"));
        });

        // A drag and drop gesture.
        lblChip = new Label("Drag me to the bin");
        lblChip.setStyle("-fx-border-color: steelblue; -fx-padding: 6;");
        lblChip.setOnDragDetected(e -> {
            Dragboard board = lblChip.startDragAndDrop(TransferMode.MOVE);
            ClipboardContent clipboard = new ClipboardContent();
            clipboard.putString("chip");
            board.setContent(clipboard);
            e.consume();
        });
        lblBin = new Label("Bin");
        lblBin.setStyle("-fx-border-color: gray; -fx-border-style: dashed; -fx-padding: 6 40 6 40;");
        lblBin.setOnDragOver(e -> {
            if (e.getDragboard().hasString()) {
                e.acceptTransferModes(TransferMode.MOVE);
            }
            e.consume();
        });
        lblBin.setOnDragDropped(e -> {
            status.setText("Dropped in the bin: " + e.getDragboard().getString());
            e.setDropCompleted(true);
            e.consume();
        });

        // A plain mouse drag.
        rctSquare = new Rectangle(10, 10, 30, 30);
        rctSquare.setFill(Color.STEELBLUE);
        rctSquare.setAccessibleText("Movable square");
        rctSquare.setOnMousePressed(e -> {
            grabX = e.getX() - rctSquare.getX();
            grabY = e.getY() - rctSquare.getY();
        });
        rctSquare.setOnMouseDragged(e -> {
            rctSquare.setX(Math.max(0, Math.min(270, e.getX() - grabX)));
            rctSquare.setY(Math.max(0, Math.min(40, e.getY() - grabY)));
            status.setText("Square at " + Math.round(rctSquare.getX()) + ", " + Math.round(rctSquare.getY()));
        });
        Pane board = new Pane(rctSquare);
        board.setStyle("-fx-border-color: lightgray;");
        board.setPrefSize(300, 70);
        board.setMaxSize(300, 70);

        // Zoomed and rotated.
        btnTilted = button("Tilted button", "Tilted button clicked");
        btnTilted.setScaleX(1.5);
        btnTilted.setScaleY(1.5);
        btnTilted.setRotate(20);
        Group tilted = new Group(btnTilted);

        // A sub scene is a second scene graph inside this one.
        btnInSubScene = button("Inside SubScene", "SubScene button clicked");
        VBox subRoot = new VBox(6, new Label("SubScene:"), btnInSubScene);
        subRoot.setPadding(new Insets(6));
        SubScene subScene = new SubScene(subRoot, 180, 70, false, SceneAntialiasing.DISABLED);
        subScene.setFill(Color.BEIGE);

        // Outside the viewport: far below and far to the right.
        btnFarRight = button("Far right button", "Far right button clicked");
        Region wide = new Region();
        wide.setMinWidth(1400);
        HBox farRight = new HBox(wide, btnFarRight);
        Region tall = new Region();
        tall.setMinHeight(700);
        btnBottom = button("Bottom button", "Bottom button clicked");

        HBox row1 = new HBox(24, covered, underGlass, chkEnable, grpDisabled);
        row1.setAlignment(Pos.CENTER_LEFT);
        HBox row2 = new HBox(24, lblChip, lblBin, board);
        row2.setAlignment(Pos.CENTER_LEFT);
        HBox row3 = new HBox(48, tilted, subScene);
        row3.setAlignment(Pos.CENTER_LEFT);
        row3.setPadding(new Insets(10, 30, 10, 30));
        content.getChildren().addAll(row1, busy, row2, row3, farRight, tall, btnBottom);
        setContent(content);
    }

    private Button button(String text, String result) {
        Button button = new Button(text);
        button.setOnAction(e -> status.setText(result));
        return button;
    }
}
