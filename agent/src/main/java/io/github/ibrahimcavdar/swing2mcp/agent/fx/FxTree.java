package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.SubScene;
import javafx.scene.chart.Chart;
import javafx.scene.control.Accordion;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToolBar;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * The screen as the application built it, on the JavaFX thread: what a container holds, not the nodes its
 * skin adds. The skins of controls this does not know (the application's, a library's) are opened, as their
 * content is nowhere else.
 */
final class FxTree {

    /** A dialog adds its content whenever the application sets it, often after the buttons that are below it. */
    private static final Comparator<Node> FROM_THE_TOP = new Comparator<Node>() {
        public int compare(Node a, Node b) {
            return Double.compare(a.getBoundsInParent().getMinY(), b.getBoundsInParent().getMinY());
        }
    };

    private FxTree() {
    }

    /** Controls that are one thing on screen: what is inside them is the skin's, or their items. */
    static boolean isLeaf(Node node) {
        return node instanceof Labeled && !(node instanceof TitledPane) || node instanceof TextInputControl
                || node instanceof ComboBoxBase || node instanceof ChoiceBox || node instanceof Spinner
                || node instanceof ListView || node instanceof TableView || node instanceof TreeTableView
                || node instanceof TreeView || node instanceof Slider || node instanceof ProgressIndicator
                || node instanceof MenuBar || node instanceof ScrollBar || node instanceof Separator
                || node instanceof Chart || isDrawnElsewhere(node) || FxLookalikes.isTextArea(node);
    }

    /** Web and media content: its inside is no scene graph. By name, as their modules are often absent. */
    static boolean isDrawnElsewhere(Node node) {
        return isA(node, "javafx.scene.web.WebView") || isA(node, "javafx.scene.media.MediaView");
    }

    private static boolean isA(Node node, String className) {
        for (Class<?> c = node.getClass(); c != null && c != Node.class; c = c.getSuperclass()) {
            if (c.getName().equals(className)) {
                return true;
            }
        }
        return false;
    }

    /** The text of the page that a web view shows, or "": also for any other node. */
    static String webText(Node node) {
        return isA(node, "javafx.scene.web.WebView") ? FxInternals.webText(node) : "";
    }

    /**
     * What a container holds, in its order; empty for a leaf. Hidden tabs and collapsed panes are left out;
     * whether a child is {@link FxWindows#isVisible visible} is for the caller to look at.
     */
    static List<Node> children(Node node) {
        if (isLeaf(node)) {
            return Collections.emptyList();
        }
        if (node instanceof SubScene) {
            return one(((SubScene) node).getRoot());
        }
        if (node instanceof TabPane) {
            Tab tab = ((TabPane) node).getSelectionModel() == null ? null
                    : ((TabPane) node).getSelectionModel().getSelectedItem();
            return one(tab == null ? null : tab.getContent());
        }
        if (node instanceof TitledPane) {
            TitledPane pane = (TitledPane) node;
            return one(pane.isExpanded() || !pane.isCollapsible() ? pane.getContent() : null);
        }
        if (node instanceof Accordion) {
            return new ArrayList<Node>(((Accordion) node).getPanes());
        }
        if (node instanceof ScrollPane) {
            return one(((ScrollPane) node).getContent());
        }
        if (node instanceof SplitPane) {
            return new ArrayList<Node>(((SplitPane) node).getItems());
        }
        if (node instanceof ToolBar) {
            List<Node> shown = new ArrayList<Node>(((ToolBar) node).getItems());
            shown.removeAll(overflow((ToolBar) node));
            return shown;
        }
        if (node instanceof ButtonBar) {
            return new ArrayList<Node>(((ButtonBar) node).getButtons());
        }
        if (node instanceof Parent) {
            List<Node> children = new ArrayList<Node>(((Parent) node).getChildrenUnmodifiable());
            if (node instanceof DialogPane) {
                Collections.sort(children, FROM_THE_TOP);
            }
            return children;
        }
        return Collections.emptyList();
    }

    /** Items a tool bar has no room for: its skin takes them out and into a menu, a window of its own while open. */
    static List<Node> overflow(ToolBar bar) {
        List<Node> hidden = new ArrayList<Node>();
        if (bar.getSkin() != null) {
            for (Node item : bar.getItems()) {
                if (item.getScene() != bar.getScene()) {
                    hidden.add(item);
                }
            }
        }
        return hidden;
    }

    private static List<Node> one(Node node) {
        return node == null ? Collections.<Node>emptyList() : Collections.singletonList(node);
    }
}
