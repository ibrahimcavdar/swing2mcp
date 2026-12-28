package com.acme.fx;

import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

/**
 * A custom-painted map: it has no child controls and no text that could be read from the scene graph.
 * Dragging with the mouse pans it, the wheel zooms. It also knows where the mouse points, and a click
 * drops a pin there: it relies on the mouse moving before it clicks.
 */
public class MapCanvas extends Pane {

    private static final Object[][] PLACES = {
            {"Old Town", 0, 0}, {"Harbor", -320, 140}, {"Airport", 420, -220}, {"Stadium", 180, 160},
            {"University", -150, -230}, {"Station", 60, -90}, {"Lighthouse", -560, 260}, {"Factory", 640, 120}};

    private final Canvas canvas = new Canvas();
    private double centerX;
    private double centerY;
    private double zoom = 1.0;
    private boolean pressed;
    private double dragX;
    private double dragY;
    private double startX;
    private double startY;
    private Runnable onChange;
    /** Where the mouse was last seen moving inside the map, in pixels; null when it is outside. */
    private int[] pointer;
    /** Where the pin was dropped, in pixels at that time, and the same place in map units. */
    private int[] pin;
    private double pinX;
    private double pinY;

    public MapCanvas() {
        setPrefSize(420, 360);
        setMinSize(0, 0);
        getChildren().add(canvas);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        canvas.widthProperty().addListener(o -> paint());
        canvas.heightProperty().addListener(o -> paint());

        setOnMousePressed(e -> {
            pressed = true;
            dragX = e.getX();
            dragY = e.getY();
            startX = centerX;
            startY = centerY;
            setCursor(Cursor.MOVE);
        });
        setOnMouseDragged(e -> {
            if (!pressed) {
                return;
            }
            centerX = startX - (e.getX() - dragX) / zoom;
            centerY = startY - (e.getY() - dragY) / zoom;
            pointer = point(e.getX(), e.getY());
            changed();
        });
        setOnMouseMoved(e -> {
            pointer = point(e.getX(), e.getY());
            changed();
        });
        setOnMouseExited(e -> {
            pointer = null;
            changed();
        });
        setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.isStillSincePress() && pointer != null) {
                pin = pointer.clone();
                pinX = centerX + (pointer[0] - getWidth() / 2.0) / zoom;
                pinY = centerY + (pointer[1] - getHeight() / 2.0) / zoom;
                changed();
            }
        });
        setOnMouseReleased(e -> {
            pressed = false;
            setCursor(Cursor.DEFAULT);
        });
        setOnScroll(e -> {
            if (e.getDeltaY() != 0) {
                setZoom(zoom * (e.getDeltaY() > 0 ? 1.25 : 0.8));
            }
        });
    }

    private static int[] point(double x, double y) {
        return new int[]{(int) Math.round(x), (int) Math.round(y)};
    }

    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    public void setZoom(double zoom) {
        this.zoom = Math.max(0.25, Math.min(4.0, zoom));
        changed();
    }

    public double getZoom() {
        return zoom;
    }

    /** Back to the start: Old Town in the middle, 100%. */
    public void home() {
        centerX = 0;
        centerY = 0;
        setZoom(1.0);
    }

    public String describeView() {
        return "View center: " + Math.round(centerX) + ", " + Math.round(centerY) + " | zoom " + Math.round(zoom * 100) + "%";
    }

    public String describePointer() {
        return "Pointer: " + (pointer == null ? "outside" : pointer[0] + ", " + pointer[1])
                + " | pin: " + (pin == null ? "none" : pin[0] + ", " + pin[1]);
    }

    private void changed() {
        paint();
        if (onChange != null) {
            onChange.run();
        }
    }

    private void paint() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(Color.web("#DCEBD5"));
        g.fillRect(0, 0, w, h);
        // grid every 100 map units
        g.setStroke(Color.web("#B5C9AC"));
        g.setFill(Color.web("#B5C9AC"));
        g.setLineWidth(1);
        g.setFont(Font.font(10));
        double left = centerX - w / 2.0 / zoom;
        double top = centerY - h / 2.0 / zoom;
        for (long gx = (long) Math.floor(left / 100) * 100; screenX(gx) < w; gx += 100) {
            double x = screenX(gx);
            g.strokeLine(x, 0, x, h);
            g.fillText(String.valueOf(gx), x + 2, 10);
        }
        for (long gy = (long) Math.floor(top / 100) * 100; screenY(gy) < h; gy += 100) {
            double y = screenY(gy);
            g.strokeLine(0, y, w, y);
            g.fillText(String.valueOf(gy), 2, y - 2);
        }
        // a river
        g.setStroke(Color.web("#7FB2E5"));
        g.setLineWidth(Math.max(2, 14 * zoom));
        g.strokeLine(screenX(-700), screenY(320), screenX(700), screenY(-260));
        g.setLineWidth(1);
        g.setFont(Font.font(Font.getDefault().getFamily(), FontWeight.BOLD, 12));
        for (Object[] place : PLACES) {
            double x = screenX((Integer) place[1]);
            double y = screenY((Integer) place[2]);
            g.setFill(Color.web("#C0392B"));
            g.fillOval(x - 5, y - 5, 10, 10);
            g.setFill(Color.DARKSLATEGRAY);
            g.fillText((String) place[0], x + 8, y + 4);
        }
        if (pin != null) {
            double x = screenX(pinX);
            double y = screenY(pinY);
            g.setFill(Color.web("#2C3E50"));
            g.fillPolygon(new double[]{x, x - 6, x + 6}, new double[]{y, y - 16, y - 16}, 3);
        }
        // crosshair at the view center
        g.setStroke(Color.BLACK);
        g.strokeLine(w / 2 - 8, h / 2, w / 2 + 8, h / 2);
        g.strokeLine(w / 2, h / 2 - 8, w / 2, h / 2 + 8);
    }

    private double screenX(double mapX) {
        return Math.round((mapX - centerX) * zoom + canvas.getWidth() / 2.0);
    }

    private double screenY(double mapY) {
        return Math.round((mapY - centerY) * zoom + canvas.getHeight() / 2.0);
    }
}
