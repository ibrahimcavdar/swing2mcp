package com.acme.fx;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/**
 * Mimics a typical legacy desktop product: a splash screen while services are
 * initialised (slow startup), then a modal login dialog, then the main window.
 *
 * System properties:
 *   demo.startupDelayMs  simulated startup time, default 4000
 */
public class DemoApp extends Application {

    private final Label lblStep = new Label("Starting...");
    private final ProgressBar progress = new ProgressBar(0);

    @Override
    public void start(Stage primaryStage) {
        final long startupDelay = Long.getLong("demo.startupDelayMs", 4000L);
        final Stage splash = createSplash();
        splash.show();

        Thread startup = new Thread(new Runnable() {
            public void run() {
                String[] steps = {"Reading configuration", "Connecting to database", "Starting services",
                        "Preparing screens"};
                for (int i = 0; i < steps.length; i++) {
                    setStep(steps[i], (i + 1.0) / steps.length);
                    try {
                        Thread.sleep(startupDelay / steps.length);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                Platform.runLater(new Runnable() {
                    public void run() {
                        // Shown before the splash closes, so there is always a window open.
                        LoginDialog login = new LoginDialog();
                        login.setOnShown(e -> splash.close());
                        login.showAndWait(); // blocks until closed
                        if (!login.isAuthenticated()) {
                            Platform.exit();
                            System.exit(0);
                        }
                        new MainWindow(primaryStage, login.getUserName());
                        primaryStage.show();
                    }
                });
            }
        }, "startup");
        startup.setDaemon(true);
        startup.start();
    }

    private Stage createSplash() {
        Label title = new Label("ACME Customer Manager 3.2");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");
        progress.setMaxWidth(Double.MAX_VALUE);
        BorderPane content = new BorderPane();
        content.setPadding(new Insets(16));
        content.setTop(title);
        content.setCenter(lblStep);
        content.setBottom(progress);
        BorderPane.setAlignment(lblStep, javafx.geometry.Pos.CENTER_LEFT);
        Stage stage = new Stage(StageStyle.UNDECORATED);
        stage.setScene(new Scene(content, 360, 120));
        return stage;
    }

    private void setStep(final String step, final double fraction) {
        Platform.runLater(new Runnable() {
            public void run() {
                lblStep.setText(step + "...");
                progress.setProgress(fraction);
            }
        });
    }
}
