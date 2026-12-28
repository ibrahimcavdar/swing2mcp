package com.acme.fx.spring;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/**
 * The same kind of application wired by Spring: windows, screens and their controller are beans.
 * As {@code com.acme.fx.Main}, this class is no Application, so that JavaFX may be on the class path:
 *
 * <pre>java -cp demo-fx/target/demo-fx.jar com.acme.fx.spring.SpringMain</pre>
 */
public class SpringMain {

    public static void main(String[] args) {
        Application.launch(SpringFxApp.class, args);
    }

    public static class SpringFxApp extends Application {

        private AnnotationConfigApplicationContext context;

        @Override
        public void start(Stage stage) {
            // The beans are made here, on the FX thread, where windows may be created.
            context = new AnnotationConfigApplicationContext(Beans.class);
            context.registerShutdownHook();
            // A second hook, as libraries add them.
            Runtime.getRuntime().addShutdownHook(new Thread("application-hook"));
            stage.setTitle("ACME Orders (Spring)");
            stage.setScene(context.getBean("mainScene", javafx.scene.Scene.class));
            stage.setOnHidden(e -> {
                Platform.exit();
                System.exit(0);
            });
            stage.show();
        }
    }
}
