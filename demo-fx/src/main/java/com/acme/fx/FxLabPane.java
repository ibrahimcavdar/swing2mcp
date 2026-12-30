package com.acme.fx;

import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;

/** What only JavaFX has, or does differently. Every action reports in the status bar. */
public class FxLabPane extends TabPane {

    public FxLabPane(Label status) {
        setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
        getTabs().add(new Tab("Data", new LabDataPane(status)));
        getTabs().add(new Tab("Controls", new LabControlsPane(status)));
        getTabs().add(new Tab("Windows", new LabWindowsPane(status)));
        getTabs().add(new Tab("Tricky", new LabTrickyPane(status)));
        getTabs().add(new Tab("Menus", new LabMenusPane(status)));
        getTabs().add(new Tab("Dialogs", new LabDialogsPane(status)));
        getTabs().add(new Tab("Stages", new LabStagesPane(status)));
        getTabs().add(new Tab("Grids", new LabGridsPane(status)));
        getTabs().add(new Tab("Lists", new LabListsPane(status)));
        getTabs().add(new Tab("Overflow", new LabOverflowPane(status)));
        getTabs().add(new Tab("Nodes", new LabNodesPane(status)));
        getTabs().add(new Tab("Gestures", new LabGesturesPane(status)));
        getTabs().add(new Tab("Life", new LabLifecyclePane(status)));
        getTabs().add(new Tab("Lookalikes", new LabLookalikesPane(status)));
    }
}
