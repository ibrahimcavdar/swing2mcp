package com.acme.fx;

import javafx.event.EventTarget;
import javafx.scene.Node;
import javafx.scene.control.TableRow;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

/** Mouse gestures on table rows. */
final class Rows {

    private Rows() {
    }

    /** A primary double click on a row with data; not on the header, a scroll bar or the empty area. */
    static boolean doubleClicked(MouseEvent e) {
        if (e.getButton() != MouseButton.PRIMARY || e.getClickCount() != 2) {
            return false;
        }
        EventTarget target = e.getTarget();
        for (Node node = target instanceof Node ? (Node) target : null; node != null; node = node.getParent()) {
            if (node instanceof TableRow) {
                return !((TableRow<?>) node).isEmpty();
            }
        }
        return false;
    }
}
