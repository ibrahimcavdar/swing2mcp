package com.acme.fx;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Skin;
import javafx.scene.control.SkinBase;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

/** Controls as popular libraries make them, which extend none of JavaFX's that look the same. */
public class LabLookalikesPane extends VBox {

    public LabLookalikesPane(Label status) {
        super(8);
        setPadding(new Insets(8));

        // An icon font shows its icons as characters of the area for private use.
        Button archive = Ui.button("", () -> status.setText("Archived"));
        archive.setGraphic(new Text("\uf187"));
        archive.setTooltip(new Tooltip("Archive"));

        Switch dark = new Switch("Dark mode");
        dark.selectedProperty().addListener((observable, old, on) -> status.setText("Dark mode " + (on ? "on" : "off")));

        CodePane code = new CodePane("let a = 1");
        code.setId("txtCode");

        PasswordBox pin = new PasswordBox();
        getChildren().addAll(new HBox(8, archive, dark), code, new HBox(8, new Label("Pin:"), pin));
    }

    /** On or off; only the knob takes the mouse, not the text. */
    static class Switch extends Labeled {
        private final BooleanProperty selected = new SimpleBooleanProperty();

        Switch(String text) {
            super(text);
        }

        public BooleanProperty selectedProperty() {
            return selected;
        }

        public boolean isSelected() {
            return selected.get();
        }

        public void setSelected(boolean on) {
            selected.set(on);
        }

        @Override
        protected Skin<?> createDefaultSkin() {
            Text text = new Text();
            text.textProperty().bind(textProperty());
            Circle knob = new Circle(7);
            knob.setMouseTransparent(true);
            StackPane area = new StackPane(knob);
            area.getStyleClass().add("thumb-area");
            area.setMinWidth(40);
            area.setStyle("-fx-background-color: silver; -fx-background-radius: 8;");
            area.setOnMouseReleased(e -> setSelected(!isSelected()));
            selected.addListener((observable, old, on) ->
                    StackPane.setAlignment(knob, on ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT));
            StackPane.setAlignment(knob, Pos.CENTER_LEFT);
            return new SkinBase<Switch>(this) {
                {
                    getChildren().add(new HBox(120, text, area));
                }
            };
        }
    }

    /** A text area that draws every word by itself, as those for source code do. */
    static class CodePane extends StackPane {
        private final TextFlow words = new TextFlow();
        private String text = "";
        private int from;
        private int to;

        CodePane(String text) {
            getChildren().add(words);
            setMinHeight(60);
            setStyle("-fx-border-color: gray;");
            setFocusTraversable(true);
            setOnMousePressed(e -> requestFocus());
            setOnKeyTyped(e -> {
                if (!e.getCharacter().isEmpty() && e.getCharacter().charAt(0) >= ' ') {
                    type(e.getCharacter());
                }
            });
            setOnKeyPressed(e -> {
                if (e.getCode() == KeyCode.ENTER) {
                    type("\n");
                }
            });
            replaceText(text);
        }

        private void type(String typed) {
            int at = from + typed.length();
            replaceText(text.substring(0, from) + typed + text.substring(to));
            selectRange(at, at);
        }

        public String getText() {
            return text;
        }

        public boolean isEditable() {
            return true;
        }

        public void selectRange(int anchor, int caret) {
            from = Math.min(anchor, caret);
            to = Math.max(anchor, caret);
        }

        public void appendText(String added) {
            replaceText(text + added);
        }

        public void replaceText(String replacement) {
            text = replacement;
            selectRange(text.length(), text.length());
            words.getChildren().clear();
            for (String word : text.split("(?<=\\s)")) {
                words.getChildren().add(new Text(word));
            }
        }
    }

    /** Shows dots, but is only a text field to JavaFX. */
    static class PasswordBox extends TextField {
        PasswordBox() {
            setStyle("-fx-text-fill: transparent;");
        }
    }
}
