package com.acme.fx;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

/** The message boxes of the application. */
final class Dialogs {

    private Dialogs() {
    }

    static void message(Window owner, Alert.AlertType type, String title, String text) {
        alert(owner, type, title, text, ButtonType.OK).showAndWait();
    }

    static boolean yesNo(Window owner, Alert.AlertType type, String title, String text) {
        return alert(owner, type, title, text, ButtonType.YES, ButtonType.NO)
                .showAndWait().orElse(ButtonType.NO) == ButtonType.YES;
    }

    private static Alert alert(Window owner, Alert.AlertType type, String title, String text, ButtonType... buttons) {
        Alert alert = new Alert(type, text, buttons);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(null);
        return alert;
    }
}
