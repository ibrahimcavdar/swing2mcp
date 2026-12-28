package com.acme.fx;

import javafx.application.Platform;
import javafx.embed.swing.JFXPanel;
import javafx.embed.swing.SwingNode;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.TransferHandler;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;

/** Both toolkits in one window: a JFrame holding a JFXPanel, and a Stage holding a SwingNode. */
public class MixedMain {

    public static void main(String[] args) {
        SwingUtilities.invokeLater(MixedMain::createSwingWindow);
    }

    private static void createSwingWindow() {
        JFrame frame = new JFrame("Mixed: Swing with JavaFX");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JTextField txtSwingName = new JTextField(16);
        JButton btnSwingGreet = new JButton("Greet from Swing");
        JLabel lblSwingStatus = new JLabel("Ready");
        btnSwingGreet.addActionListener(e -> lblSwingStatus.setText("Swing says hello, " + txtSwingName.getText()));
        JLabel lblSwingName = new JLabel("Swing name:");
        lblSwingName.setLabelFor(txtSwingName);
        JPanel top = new JPanel();
        top.add(lblSwingName);
        top.add(txtSwingName);
        top.add(btnSwingGreet);
        JFXPanel fxPanel = new JFXPanel(); // also starts the JavaFX toolkit
        frame.add(top, BorderLayout.NORTH);
        frame.add(fxPanel, BorderLayout.CENTER);
        JPanel south = new JPanel(new GridLayout(0, 1));
        south.add(swingExtras(frame));
        south.add(lblSwingStatus);
        frame.add(south, BorderLayout.SOUTH);
        frame.setSize(460, 360);
        frame.setLocation(120, 120);
        Platform.setImplicitExit(false);
        Platform.runLater(() -> {
            VBox inPanel = greeting("JavaFX name:", "Greet from JavaFX", "JavaFX says hello, ");
            inPanel.getChildren().add(fxExtras());
            fxPanel.setScene(new Scene(inPanel));
            createFxWindow();
        });
        frame.setVisible(true);
    }

    /** Dialogs, a busy layer, a blocked UI thread of the other toolkit and a drag across the border. */
    private static JPanel swingExtras(JFrame frame) {
        JButton dialog = new JButton("Swing dialog...");
        dialog.addActionListener(e -> JOptionPane.showMessageDialog(frame, "A Swing dialog."));
        JButton busy = new JButton("Busy 3 seconds");
        busy.addActionListener(e -> {
            JPanel glass = (JPanel) frame.getGlassPane();
            glass.addMouseListener(new MouseAdapter() {
            });
            glass.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            glass.setVisible(true);
            Timer timer = new Timer(3000, done -> glass.setVisible(false));
            timer.setRepeats(false);
            timer.start();
        });
        JButton block = new JButton("Block JavaFX 8 seconds");
        block.addActionListener(e -> Platform.runLater(() -> Ui.sleep(8000)));
        JLabel drop = new JLabel("Swing drop target");
        drop.setTransferHandler(new TransferHandler("text"));
        JPanel panel = new JPanel(new GridLayout(2, 2));
        panel.add(dialog);
        panel.add(busy);
        panel.add(block);
        panel.add(drop);
        return panel;
    }

    private static FlowPane fxExtras() {
        javafx.scene.control.Button dialog = Ui.button("JavaFX alert...",
                () -> new Alert(Alert.AlertType.INFORMATION, "A JavaFX alert.").showAndWait());
        javafx.scene.control.Button block = Ui.button("Block Swing 8 seconds",
                () -> SwingUtilities.invokeLater(() -> Ui.sleep(8000)));
        Label drag = new Label("Drag me to Swing");
        drag.setOnDragDetected(e -> {
            Dragboard board = drag.startDragAndDrop(TransferMode.COPY);
            ClipboardContent content = new ClipboardContent();
            content.putString("from JavaFX");
            board.setContent(content);
            e.consume();
        });
        return new FlowPane(6, 4, dialog, block, drag);
    }

    private static VBox greeting(String label, String buttonText, String result) {
        Label lblName = new Label(label);
        TextField txtName = new TextField();
        lblName.setLabelFor(txtName);
        Label lblStatus = new Label("Ready");
        Button button = new Button(buttonText);
        button.setOnAction(e -> lblStatus.setText(result + txtName.getText()));
        VBox box = new VBox(6, lblName, txtName, button, lblStatus);
        box.setPadding(new Insets(8));
        return box;
    }

    private static void createFxWindow() {
        SwingNode swingNode = new SwingNode();
        VBox root = greeting("Stage name:", "Greet from the stage", "The stage says hello, ");
        root.getChildren().add(fxExtras());
        root.getChildren().add(swingNode);
        Stage stage = new Stage();
        stage.setTitle("Mixed: JavaFX with Swing");
        stage.setScene(new Scene(root, 460, 440));
        stage.setX(600);
        stage.setY(120);
        stage.setOnHidden(e -> System.exit(0));
        SwingUtilities.invokeLater(() -> {
            JPanel panel = new JPanel();
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
            panel.setBorder(BorderFactory.createTitledBorder("Embedded Swing"));
            JTextField txtEmbedded = new JTextField(16);
            JButton btnEmbedded = new JButton("Greet from the SwingNode");
            JLabel lblEmbedded = new JLabel("Ready");
            btnEmbedded.addActionListener(e -> lblEmbedded.setText("SwingNode says hello, " + txtEmbedded.getText()));
            panel.add(new JLabel("Embedded name:"));
            panel.add(txtEmbedded);
            panel.add(btnEmbedded);
            panel.add(lblEmbedded);
            JButton btnEmbeddedDialog = new JButton("Dialog from the SwingNode");
            btnEmbeddedDialog.addActionListener(e ->
                    JOptionPane.showMessageDialog(btnEmbeddedDialog, "A Swing dialog from the SwingNode."));
            panel.add(btnEmbeddedDialog);
            swingNode.setContent(panel);
        });
        stage.show();
    }
}
