package com.acme.fx;

import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Accordion;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Spinner;
import javafx.scene.control.SplitMenuButton;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** The standard form controls. */
public class LabControlsPane extends HBox {

    private final Label status;
    private ComboBox<String> cmbFruit;
    private ComboBox<String> cmbColor;
    private ChoiceBox<String> chcPriority;
    private DatePicker dpDue;
    private ColorPicker cpAccent;
    private Spinner<Integer> spnCopies;
    private TextField txtDigits;
    private TextArea txtComment;
    private PasswordField txtPin;
    private Accordion accSettings;
    private TitledPane tpMore;
    private MenuButton mbActions;
    private SplitMenuButton smbExport;
    private ProgressBar prgTask;
    private Button btnStartTask;
    private Button btnUseResult;

    public LabControlsPane(Label status) {
        super(16);
        this.status = status;
        setPadding(new Insets(8));
        getChildren().addAll(fields(), others());
    }

    private GridPane fields() {
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);

        cmbFruit = new ComboBox<>();
        cmbFruit.getItems().addAll("Apple", "Banana", "Cherry");
        cmbFruit.setEditable(true);
        cmbFruit.setOnAction(e -> status.setText("Fruit: " + cmbFruit.getValue()));
        cmbColor = new ComboBox<>();
        cmbColor.getItems().addAll("Red", "Green", "Blue");
        cmbColor.setOnAction(e -> status.setText("Color: " + cmbColor.getValue()));
        chcPriority = new ChoiceBox<>();
        chcPriority.getItems().addAll("Low", "Normal", "High");
        chcPriority.setValue("Normal");
        chcPriority.setOnAction(e -> status.setText("Priority: " + chcPriority.getValue()));
        dpDue = new DatePicker();
        dpDue.setOnAction(e -> status.setText("Due date: " + dpDue.getValue()));
        cpAccent = new ColorPicker();
        cpAccent.setOnAction(e -> status.setText("Accent: " + cpAccent.getValue()));
        spnCopies = new Spinner<>(1, 50, 1);
        spnCopies.setEditable(true);
        spnCopies.valueProperty().addListener((observable, old, value) -> status.setText("Copies: " + value));
        txtDigits = new TextField();
        // Letters are rejected before they reach the field, also from setText.
        txtDigits.setTextFormatter(new TextFormatter<String>(change -> {
            if (change.getControlNewText().matches("\\d*")) {
                return change;
            }
            status.setText("Rejected: " + change.getText());
            return null;
        }));
        txtDigits.setOnAction(e -> status.setText("Amount: " + txtDigits.getText()));
        txtComment = new TextArea();
        txtComment.setPrefRowCount(3);
        txtComment.setPrefColumnCount(16);
        txtComment.textProperty().addListener((observable, old, text) -> status.setText("Comment: " + text.length() + " characters"));
        txtPin = new PasswordField();
        txtPin.setPromptText("4 digits");
        txtPin.setOnAction(e -> status.setText("PIN entered: " + txtPin.getText().length() + " characters"));

        row(grid, 0, "Fruit:", cmbFruit);
        row(grid, 1, "Color:", cmbColor);
        row(grid, 2, "Priority:", chcPriority);
        row(grid, 3, "Due date:", dpDue);
        row(grid, 4, "Accent:", cpAccent);
        row(grid, 5, "Copies:", spnCopies);
        row(grid, 6, "Amount (digits):", txtDigits);
        row(grid, 7, "Comment:", txtComment);
        row(grid, 8, "PIN:", txtPin);
        return grid;
    }

    private static void row(GridPane grid, int row, String text, javafx.scene.Node field) {
        grid.addRow(row, new Label(text), field);
    }

    private VBox others() {
        TextField txtTitle = new TextField();
        txtTitle.setPromptText("Title");
        CheckBox chkDebug = new CheckBox("Debug mode");
        chkDebug.setOnAction(e -> status.setText("Debug mode: " + chkDebug.isSelected()));
        TitledPane general = new TitledPane("General", new VBox(4, new Label("Title:"), txtTitle));
        TitledPane advanced = new TitledPane("Advanced", chkDebug);
        accSettings = new Accordion(general, advanced);
        accSettings.setExpandedPane(general);
        accSettings.expandedPaneProperty().addListener((observable, old, pane) ->
                status.setText("Section: " + (pane == null ? "none" : pane.getText())));

        Button btnReset = new Button("Reset options");
        btnReset.setOnAction(e -> status.setText("Options reset"));
        tpMore = new TitledPane("More options", btnReset);
        tpMore.setExpanded(false);
        tpMore.setAnimated(false);
        tpMore.expandedProperty().addListener((observable, was, expanded) ->
                status.setText("More options " + (expanded ? "opened" : "closed")));

        Menu moveTo = new Menu("Move to");
        moveTo.getItems().addAll(item("Left"), item("Right"));
        mbActions = new MenuButton("Actions");
        mbActions.getItems().addAll(item("Duplicate"), item("Archive"), moveTo);
        smbExport = new SplitMenuButton(item("CSV"), item("PDF"));
        smbExport.setText("Export");
        smbExport.setOnAction(e -> status.setText("Export with defaults"));

        ToggleGroup size = new ToggleGroup();
        HBox radios = new HBox(8);
        for (String name : new String[]{"Small", "Medium", "Large"}) {
            RadioButton radio = new RadioButton(name);
            radio.setToggleGroup(size);
            radio.setSelected("Medium".equals(name));
            radio.setOnAction(e -> status.setText("Size: " + name));
            radios.getChildren().add(radio);
        }
        ToggleGroup align = new ToggleGroup();
        HBox toggles = new HBox();
        for (String name : new String[]{"Align left", "Align center", "Align right"}) {
            ToggleButton toggle = new ToggleButton(name);
            toggle.setToggleGroup(align);
            toggle.setOnAction(e -> status.setText(toggle.isSelected() ? name : "No alignment"));
            toggles.getChildren().add(toggle);
        }

        Hyperlink lnkManual = new Hyperlink("Read the manual");
        lnkManual.setOnAction(e -> status.setText("Manual opened"));

        prgTask = new ProgressBar(0);
        btnStartTask = new Button("Start task");
        btnUseResult = new Button("Use result");
        btnUseResult.setDisable(true);
        btnStartTask.setOnAction(e -> startTask());
        btnUseResult.setOnAction(e -> status.setText("Result used"));

        return new VBox(8, accSettings, tpMore, new HBox(8, mbActions, smbExport), radios, toggles, lnkManual,
                new HBox(8, btnStartTask, prgTask, btnUseResult));
    }

    private MenuItem item(String name) {
        MenuItem item = new MenuItem(name);
        item.setOnAction(e -> {
            status.setText("Chosen: " + name);
            e.consume();
        });
        return item;
    }

    /** A background task of two seconds; the result button is enabled when it ends. */
    private void startTask() {
        Task<Void> task = new Task<Void>() {
            @Override
            protected Void call() throws InterruptedException {
                for (int i = 1; i <= 20; i++) {
                    Thread.sleep(100);
                    updateProgress(i, 20);
                }
                return null;
            }
        };
        btnStartTask.setDisable(true);
        btnUseResult.setDisable(true);
        prgTask.progressProperty().bind(task.progressProperty());
        task.setOnSucceeded(e -> {
            btnStartTask.setDisable(false);
            btnUseResult.setDisable(false);
            status.setText("Task finished");
        });
        status.setText("Task started");
        Thread thread = new Thread(task, "lab-task");
        thread.setDaemon(true);
        thread.start();
    }
}
