package com.acme.fx;

import javafx.geometry.Insets;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;

import java.util.Random;

public class ReportPane extends BorderPane {

    private ChartPane chart;
    private Button btnRefresh;

    public ReportPane() {
        chart = new ChartPane();
        btnRefresh = new Button("Refresh");
        btnRefresh.setOnAction(e -> chart.randomize());
        HBox top = new HBox(btnRefresh);
        top.setPadding(new Insets(6));
        setTop(top);
        setCenter(chart);
    }

    /** Custom-painted: no child controls, text only exists as pixels. */
    static class ChartPane extends Pane {
        private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun"};
        private final int[] values = {12, 19, 7, 23, 15, 28};
        private final Random random = new Random();
        private final Canvas canvas = new Canvas();

        ChartPane() {
            getChildren().add(canvas);
            canvas.widthProperty().bind(widthProperty());
            canvas.heightProperty().bind(heightProperty());
            canvas.widthProperty().addListener(o -> paint());
            canvas.heightProperty().addListener(o -> paint());
        }

        void randomize() {
            for (int i = 0; i < values.length; i++) {
                values[i] = 5 + random.nextInt(30);
            }
            paint();
        }

        private void paint() {
            double width = canvas.getWidth();
            double height = canvas.getHeight();
            GraphicsContext g = canvas.getGraphicsContext2D();
            g.setFill(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.setFill(Color.DARKSLATEGRAY);
            g.fillText("Monthly Sales (units)", 20, 24);
            int barWidth = Math.max(10, ((int) width - 60) / values.length - 10);
            int baseY = (int) height - 30;
            for (int i = 0; i < values.length; i++) {
                int h = values[i] * Math.max(1, (baseY - 50) / 35);
                int x = 30 + i * (barWidth + 10);
                g.setFill(Color.rgb(70, 110, 180));
                g.fillRect(x, baseY - h, barWidth, h);
                g.setFill(Color.DARKSLATEGRAY);
                g.fillText(MONTHS[i], x, baseY + 16);
                g.fillText(String.valueOf(values[i]), x, baseY - h - 4);
            }
        }
    }
}
