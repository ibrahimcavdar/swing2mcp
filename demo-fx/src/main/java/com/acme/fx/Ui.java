package com.acme.fx;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Small building blocks of the lab panes. */
final class Ui {

    private Ui() {
    }

    static Button button(String text, Runnable action) {
        Button button = new Button(text);
        button.setOnAction(e -> action.run());
        return button;
    }

    static VBox labeled(String text, Node field) {
        Label label = new Label(text);
        label.setLabelFor(field);
        if (field instanceof Region) {
            VBox.setVgrow(field, Priority.ALWAYS);
        }
        return new VBox(4, label, field);
    }

    /** Blocks the calling thread, which the lab does on purpose on a UI thread. */
    static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
