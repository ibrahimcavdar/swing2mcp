package com.acme.fx.spring;

import javafx.scene.control.Label;

public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    void place(String customer, Label result) {
        result.setText("Order " + orderService.place() + " for " + customer);
    }
}
