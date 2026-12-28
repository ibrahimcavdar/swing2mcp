package com.acme.fx;

import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.Skin;
import javafx.scene.control.SkinBase;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;

/** A control of the application's own: a text field and five stars, drawn by its own skin. */
public class RatingControl extends Control {

    private final IntegerProperty rating = new SimpleIntegerProperty();
    private final TextField txtReviewer = new TextField();

    public IntegerProperty ratingProperty() {
        return rating;
    }

    @Override
    protected Skin<?> createDefaultSkin() {
        return new SkinBase<RatingControl>(this) {
            {
                txtReviewer.setPromptText("Reviewer");
                HBox box = new HBox(4, txtReviewer);
                for (int i = 1; i <= 5; i++) {
                    final int stars = i;
                    Label star = new Label("\u2606");
                    star.setStyle("-fx-font-size: 18px;");
                    star.setOnMouseClicked(e -> rating.set(stars));
                    rating.addListener((observable, old, value) ->
                            star.setText(value.intValue() >= stars ? "\u2605" : "\u2606"));
                    box.getChildren().add(star);
                }
                getChildren().add(box);
            }
        };
    }
}
