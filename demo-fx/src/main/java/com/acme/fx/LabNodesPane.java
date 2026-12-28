package com.acme.fx;

import javafx.geometry.Insets;
import javafx.scene.Group;
import javafx.scene.PerspectiveCamera;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.Box;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.scene.transform.Rotate;

/** Nodes that are no standard control, hidden in unusual ways, or many. */
public class LabNodesPane extends ScrollPane {

    private final Label status;
    private int shiftPresses;

    public LabNodesPane(Label status) {
        this.status = status;
        VBox content = new VBox(10);
        content.setPadding(new Insets(8));
        content.getStylesheets().add(LabNodesPane.class.getResource("lab.css").toExternalForm());
        content.getChildren().addAll(ownControls(), hidden(), fields(), large());
        setContent(content);
    }

    private HBox ownControls() {
        RatingControl rating = new RatingControl();
        rating.ratingProperty().addListener((observable, old, value) -> status.setText("Rating: " + value));

        // A plain shape with a tooltip and a click handler.
        Rectangle swatch = new Rectangle(24, 24, Color.ORANGE);
        Tooltip.install(swatch, new Tooltip("Highlight colour"));
        swatch.setOnMouseClicked(e -> status.setText("Highlight colour clicked"));

        Hyperlink terms = new Hyperlink("terms of use");
        terms.setOnAction(e -> status.setText("Terms opened"));
        TextFlow flow = new TextFlow(new Text("By saving you accept the "), terms, new Text(" of ACME."));
        flow.setPrefWidth(220);

        WritableImage picture = new WritableImage(32, 32);
        for (int x = 0; x < 32; x++) {
            for (int y = 0; y < 32; y++) {
                picture.getPixelWriter().setColor(x, y, (x / 8 + y / 8) % 2 == 0 ? Color.NAVY : Color.GOLD);
            }
        }
        ImageView logo = new ImageView(picture);
        logo.setAccessibleText("Company logo");
        logo.setOnMouseClicked(e -> status.setText("Logo clicked"));

        // A three dimensional scene.
        Box box = new Box(40, 40, 40);
        box.setMaterial(new PhongMaterial(Color.STEELBLUE));
        box.setTranslateX(45);
        box.setTranslateY(35);
        box.getTransforms().add(new Rotate(30, Rotate.Y_AXIS));
        box.setOnMouseClicked(e -> status.setText("Box clicked"));
        SubScene space = new SubScene(new Group(box), 90, 70, true, SceneAntialiasing.DISABLED);
        space.setCamera(new PerspectiveCamera());
        space.setFill(Color.LAVENDER);

        return new HBox(16, rating, swatch, flow, logo, space);
    }

    private FlowPane hidden() {
        Button transparent = Ui.button("Fully transparent", () -> status.setText("Fully transparent clicked"));
        transparent.setOpacity(0);
        Button invisible = Ui.button("Invisible", () -> status.setText("Invisible clicked"));
        invisible.setVisible(false);
        // Not laid out by its parent, but visible where it was put.
        Button unmanaged = Ui.button("Unmanaged", () -> status.setText("Unmanaged clicked"));
        unmanaged.setManaged(false);
        unmanaged.resizeRelocate(0, 0, 100, 25);
        Pane loose = new Pane(unmanaged);
        loose.setPrefSize(110, 28);
        Button unsized = Ui.button("No size", () -> status.setText("No size clicked"));
        unsized.setMinSize(0, 0);
        unsized.setPrefSize(0, 0);
        unsized.setMaxSize(0, 0);

        CheckBox all = new CheckBox("Select all");
        all.setAllowIndeterminate(true);
        all.setIndeterminate(true);
        all.setOnAction(e -> status.setText("Select all: "
                + (all.isIndeterminate() ? "mixed" : String.valueOf(all.isSelected()))));
        CheckBox partly = new CheckBox("Partly installed");
        partly.setIndeterminate(true);

        Label literal = new Label("File__name");
        literal.setMnemonicParsing(true);
        literal.getStyleClass().add("lab-note");
        return new FlowPane(8, 8, transparent, invisible, loose, unsized, all, partly, literal);
    }

    private VBox fields() {
        TextField source = new TextField();
        TextField mirror = new TextField();
        mirror.textProperty().bind(source.textProperty());

        TextField promo = new TextField();
        promo.textProperty().addListener((observable, old, text) -> {
            if (text.length() == 3) {
                Dialogs.message(getScene().getWindow(), Alert.AlertType.INFORMATION, "Promo Code",
                        "Codes have 3 letters: " + text);
            }
        });

        // Keeps F5 to itself and counts the Shift key.
        TextField keys = new TextField();
        keys.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.F5) {
                status.setText("F5 taken by the field");
                e.consume();
            } else if (e.getCode() == KeyCode.SHIFT) {
                status.setText("Shift pressed " + ++shiftPresses + " times");
            }
        });
        return new VBox(4, new HBox(6, new Label("Source:"), source, new Label("Mirror:"), mirror),
                new HBox(6, new Label("Promo code:"), promo, new Label("Keys:"), keys));
    }

    private VBox large() {
        Pane poster = new Pane();
        poster.setPrefSize(6000, 6000);
        Label corner = new Label("Far corner of the poster");
        corner.relocate(5800, 5970);
        poster.getChildren().addAll(new Label("Poster"), corner);
        ScrollPane view = new ScrollPane(poster);
        view.setPrefSize(400, 90);

        FlowPane many = new FlowPane(4, 4);
        many.setPrefWrapLength(800);
        Button add = Ui.button("Add 5000 labels", () -> {
            for (int i = 1; i <= 5000; i++) {
                many.getChildren().add(new Label("Tag " + i));
            }
            status.setText("5000 labels added");
        });
        return new VBox(6, view, add, many);
    }
}
