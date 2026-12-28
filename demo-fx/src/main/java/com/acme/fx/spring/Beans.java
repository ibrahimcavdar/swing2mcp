package com.acme.fx.spring;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

@Configuration
public class Beans {

    @Bean
    public OrderService orderService() {
        return new OrderService();
    }

    @Bean
    public OrderController orderController(OrderService orderService) {
        return new OrderController(orderService);
    }

    @Bean
    public Scene mainScene(OrderController orderController) {
        TextField customer = new TextField();
        Label label = new Label("Customer:");
        label.setLabelFor(customer);
        Label result = new Label("Ready");
        Button order = new Button("Place order");
        order.setOnAction(e -> orderController.place(customer.getText(), result));
        VBox root = new VBox(8, label, customer, order, result);
        root.setStyle("-fx-padding: 12;");
        return new Scene(root, 320, 160);
    }

    /** A screen that is not shown anywhere until somebody opens it. */
    @Bean
    public Parent historyView(OrderService orderService) {
        VBox view = new VBox(6, new Label("Order history"));
        view.setStyle("-fx-padding: 12;");
        Button refresh = new Button("Refresh history");
        refresh.setOnAction(e -> view.getChildren().add(new Label(orderService.count() + " orders")));
        view.getChildren().add(refresh);
        return view;
    }

    /** A window that exists but is not shown. */
    @Bean
    @Lazy
    public Stage settingsStage() {
        Stage stage = new Stage();
        stage.setTitle("Settings");
        stage.setScene(new Scene(new VBox(new Label("Settings")), 240, 120));
        return stage;
    }
}
