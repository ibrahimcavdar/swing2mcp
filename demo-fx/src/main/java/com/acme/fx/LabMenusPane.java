package com.acme.fx;

import javafx.geometry.Insets;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Slider;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.VBox;

/** A second menu bar, with what the one of the main window does not have. */
public class LabMenusPane extends VBox {

    private final Label status;
    private int recentOpened;

    public LabMenusPane(Label status) {
        super(10);
        this.status = status;
        setPadding(new Insets(8));

        MenuBar bar = new MenuBar(viewMenu(), recentMenu(), toolsMenu(), new Menu("Empty"));

        Label lblContext = new Label("Right-click here for more options");
        lblContext.setStyle("-fx-border-color: gray; -fx-padding: 6;");
        CheckMenuItem pinned = new CheckMenuItem("Keep on top");
        pinned.setOnAction(e -> status.setText("Keep on top: " + pinned.isSelected()));
        Menu share = new Menu("Share");
        share.getItems().addAll(item("By mail"), item("As a link"));
        lblContext.setContextMenu(new ContextMenu(pinned, share));

        getChildren().addAll(new Label("A menu bar of this screen:"), bar, lblContext);
    }

    private Menu viewMenu() {
        CheckMenuItem toolbar = new CheckMenuItem("Show toolbar");
        toolbar.setSelected(true);
        toolbar.setOnAction(e -> status.setText("Show toolbar: " + toolbar.isSelected()));
        CheckMenuItem wrap = new CheckMenuItem("Word wrap");
        wrap.setAccelerator(KeyCombination.keyCombination("Ctrl+Shift+W"));
        wrap.setOnAction(e -> status.setText("Word wrap: " + wrap.isSelected()));

        ToggleGroup zoom = new ToggleGroup();
        RadioMenuItem normal = radio("Zoom 100%", zoom);
        normal.setSelected(true);
        RadioMenuItem large = radio("Zoom 150%", zoom);

        ToggleGroup order = new ToggleGroup();
        Menu sort = new Menu("Sort by");
        sort.getItems().addAll(radio("Name", order), radio("Date", order));
        Menu advanced = new Menu("Advanced");
        advanced.getItems().add(item("Reverse"));
        sort.getItems().add(advanced);

        // Items that are not text: a slider and a check box.
        Slider volume = new Slider(0, 10, 5);
        volume.setAccessibleText("Volume");
        volume.valueProperty().addListener((observable, old, value) ->
                status.setText("Volume: " + Math.round(value.doubleValue())));
        CustomMenuItem volumeItem = new CustomMenuItem(volume, false);
        CheckBox sound = new CheckBox("Play sounds");
        sound.setStyle("-fx-text-fill: black;");
        sound.setOnAction(e -> status.setText("Play sounds: " + sound.isSelected()));
        CustomMenuItem soundItem = new CustomMenuItem(sound);

        MenuItem locked = item("Locked layout");
        locked.setDisable(true);

        Menu view = new Menu("_View");
        view.getItems().addAll(toolbar, wrap, new SeparatorMenuItem(), normal, large, sort,
                new SeparatorMenuItem(), volumeItem, soundItem, locked, item("Refresh"));
        return view;
    }

    /** Its items are made each time it opens. */
    private Menu recentMenu() {
        Menu recent = new Menu("Recent");
        recent.getItems().add(new MenuItem("(empty)"));
        recent.setOnShowing(e -> {
            recentOpened++;
            recent.getItems().setAll(item("notes.txt"), item("report.pdf"), item("Opened " + recentOpened + " times"));
        });
        return recent;
    }

    private Menu toolsMenu() {
        Menu disabled = new Menu("Plugins");
        disabled.getItems().add(item("Install"));
        disabled.setDisable(true);
        MenuItem slash = item("Import / Export");
        Menu tools = new Menu("Tools");
        tools.getItems().addAll(item("Refresh"), slash, disabled);
        return tools;
    }

    private RadioMenuItem radio(String name, ToggleGroup group) {
        RadioMenuItem item = new RadioMenuItem(name);
        item.setToggleGroup(group);
        item.setOnAction(e -> status.setText("Chosen: " + name));
        return item;
    }

    private MenuItem item(String name) {
        return item(status, name);
    }

    static MenuItem item(Label status, String name) {
        MenuItem item = new MenuItem(name);
        item.setOnAction(e -> {
            status.setText("Chosen: " + name);
            e.consume();
        });
        return item;
    }
}
