package com.acme.fx;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.StringBinding;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * A busy UI thread, errors nobody catches, and the ways an application goes away.
 *
 * System properties, in milliseconds: demo.hiddenMs, how long the windows stay hidden (default 30000);
 * demo.exitKeepAliveMs, how long the process lives after JavaFX has exited (default 60000).
 */
public class LabLifecyclePane extends VBox {

    private final Label status;

    public LabLifecyclePane(Label status) {
        super(10);
        this.status = status;
        setPadding(new Insets(8));
        Screen screen = Screen.getPrimary();
        getChildren().addAll(
                new FlowPane(8, 8,
                        Ui.button("Block 8 seconds", () -> {
                            Ui.sleep(8000); // on the FX thread, on purpose
                            status.setText("Unblocked after 8 seconds");
                        }),
                        Ui.button("Install own error handler", this::ownHandler),
                        Ui.button("Start failing task", this::failingTask),
                        Ui.button("Break a binding", this::brokenBinding),
                        Ui.button("Fail in background", () -> new Thread(() -> {
                            throw new IllegalStateException("Demo failure on a background thread");
                        }, "lab-failure").start())),
                new FlowPane(8, 8,
                        Ui.button("Hide to tray", this::hideForAWhile),
                        Ui.button("Quit by closing windows", this::closeWindows),
                        Ui.button("Exit JavaFX, keep process", this::exitJavaFx)),
                new Label("Screen: " + Math.round(screen.getDpi()) + " dpi, "
                        + Math.round(screen.getBounds().getWidth()) + " x "
                        + Math.round(screen.getBounds().getHeight())));
    }

    private void ownHandler() {
        Thread.currentThread().setUncaughtExceptionHandler((thread, error) ->
                status.setText("The application handled: " + error.getMessage()));
        status.setText("Own error handler installed");
    }

    private void failingTask() {
        Task<Void> task = new Task<Void>() {
            @Override
            protected Void call() {
                throw new IllegalStateException("Demo failure inside a task");
            }
        };
        task.setOnFailed(e -> status.setText("Task failed"));
        Thread thread = new Thread(task, "lab-failing-task");
        thread.setDaemon(true);
        thread.start();
    }

    /** A binding that throws is only logged. */
    private void brokenBinding() {
        SimpleIntegerProperty divisor = new SimpleIntegerProperty(1);
        StringBinding share = Bindings.createStringBinding(() -> String.valueOf(100 / divisor.get()), divisor);
        status.textProperty().bind(share);
        divisor.set(0);
        share.get();
        status.textProperty().unbind();
        status.setText("Binding broken");
    }

    /** The main window ends the process when it is hidden; that handler must not run here. */
    private Stage detachedWindow() {
        Stage stage = (Stage) getScene().getWindow();
        stage.setOnHidden(null);
        return stage;
    }

    /** No window at all for a while, the process goes on. */
    private void hideForAWhile() {
        Stage stage = (Stage) getScene().getWindow();
        javafx.event.EventHandler<javafx.stage.WindowEvent> onHidden = stage.getOnHidden();
        Platform.setImplicitExit(false);
        detachedWindow().hide();
        Thread timer = new Thread(() -> {
            Ui.sleep(Long.getLong("demo.hiddenMs", 30000L));
            Platform.runLater(() -> {
                stage.setOnHidden(onHidden);
                stage.show();
                Platform.setImplicitExit(true);
                status.setText("Back from the tray");
            });
        }, "lab-tray");
        timer.setDaemon(true);
        timer.start();
    }

    /** No System.exit: the process ends only if no thread keeps it alive. */
    private void closeWindows() {
        Platform.setImplicitExit(true);
        detachedWindow().close();
    }

    private void exitJavaFx() {
        detachedWindow();
        Thread keeper = new Thread(() -> {
            Ui.sleep(Long.getLong("demo.exitKeepAliveMs", 60000L));
            System.exit(0);
        }, "lab-keeper");
        keeper.start();
        Platform.exit();
    }
}
