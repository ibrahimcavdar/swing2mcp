package com.acme.fx.spring;

public class OrderService {

    private int orders;

    public int place() {
        return ++orders;
    }

    public int count() {
        return orders;
    }
}
