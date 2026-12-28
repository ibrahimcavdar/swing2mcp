package com.acme.fx;

import javafx.application.Application;

/**
 * Entry point of the demo application. It does not extend Application, so that
 * "java -jar demo-fx.jar" works with JavaFX on the class path.
 *
 * System property demo.launchDelayMs: time spent before JavaFX is started, default 0.
 */
public class Main {

    public static void main(String[] args) {
        Ui.sleep(Long.getLong("demo.launchDelayMs", 0L));
        Application.launch(DemoApp.class, args);
    }
}
