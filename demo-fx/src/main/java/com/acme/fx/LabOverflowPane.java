package com.acme.fx;

import javafx.geometry.Insets;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Pagination;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;

/** A tool bar and a tab pane that do not fit, pages, charts. */
public class LabOverflowPane extends VBox {

    public LabOverflowPane(Label status) {
        super(8);
        setPadding(new Insets(8));

        ToolBar tools = new ToolBar();
        for (int i = 1; i <= 16; i++) {
            final String name = "Tool " + i;
            tools.getItems().add(Ui.button(name, () -> status.setText(name + " used")));
        }
        tools.setMaxWidth(420);

        TabPane pages = new TabPane();
        pages.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        for (int i = 1; i <= 20; i++) {
            Tab tab = new Tab("Page " + i, new Label("Content of page " + i));
            tab.setOnClosed(e -> status.setText(tab.getText() + " closed"));
            pages.getTabs().add(tab);
        }
        pages.getTabs().get(1).setDisable(true);
        pages.getTabs().get(2).setClosable(false);
        pages.getTabs().get(3).setOnCloseRequest(e -> {
            status.setText("Page 4 cannot be closed");
            e.consume();
        });
        pages.getTabs().get(4).setGraphic(new Circle(5));
        // Its table is not built until the tab is first shown.
        ListView<String> archive = new ListView<>();
        archive.getItems().addAll("Invoice 2001", "Invoice 2002");
        pages.getTabs().get(19).setContent(archive);
        pages.getSelectionModel().selectedItemProperty().addListener((observable, old, tab) ->
                status.setText("Page shown: " + (tab == null ? "none" : tab.getText())));
        pages.setMaxWidth(420);
        pages.setPrefHeight(100);

        Pagination results = new Pagination(12);
        results.setMaxPageIndicatorCount(5);
        results.setPageFactory(page -> new Label("Result page " + (page + 1) + " of 12"));
        results.currentPageIndexProperty().addListener((observable, old, page) ->
                status.setText("Result page " + (page.intValue() + 1)));
        results.setMaxWidth(420);
        results.setPrefHeight(100);

        BarChart<String, Number> bars = new BarChart<>(new CategoryAxis(), new NumberAxis());
        XYChart.Series<String, Number> sales = new XYChart.Series<>();
        sales.setName("Sales");
        sales.getData().add(new XYChart.Data<>("Q1", 12));
        sales.getData().add(new XYChart.Data<>("Q2", 18));
        sales.getData().add(new XYChart.Data<>("Q3", 9));
        bars.getData().add(sales);
        bars.setTitle("Sales by quarter");
        bars.setAnimated(false);
        bars.setPrefSize(320, 220);
        PieChart pie = new PieChart();
        pie.getData().add(new PieChart.Data("Domestic", 70));
        pie.getData().add(new PieChart.Data("Export", 30));
        pie.setTitle("Markets");
        pie.setAnimated(false);
        pie.setPrefSize(320, 220);

        getChildren().addAll(tools, pages, results, new HBox(8, bars, pie));
    }
}
