package io.github.ibrahimcavdar.swing2mcp.agent.swing;

import io.github.ibrahimcavdar.swing2mcp.agent.Text;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Window;

/** Spring beans that are Swing windows or panels. */
final class SwingBeans {

    private SwingBeans() {
    }

    static String kind(Class<?> type) {
        if (Dialog.class.isAssignableFrom(type)) {
            return "window:dialog";
        }
        if (Window.class.isAssignableFrom(type)) {
            return "window";
        }
        return JComponent.class.isAssignableFrom(type) ? "panel" : "component";
    }

    /** Runs on the EDT. Returns what was done, for the reply. */
    static String show(Object bean, String name) {
        if (bean instanceof Window) {
            Window window = (Window) bean;
            if (window.isShowing()) {
                window.toFront();
                return "Bean " + Text.quote(name) + " was already open; brought it to front";
            }
            if (window.getWidth() == 0) {
                window.pack();
            }
            window.setLocationRelativeTo(null);
            window.setVisible(true); // a modal dialog keeps the EDT in a nested loop; that is fine
            return "Opened window bean " + Text.quote(name);
        }
        Component component = (Component) bean;
        if (component.isShowing()) {
            Window window = SwingUtilities.getWindowAncestor(component);
            if (window != null) {
                window.toFront();
            }
            return "Bean " + Text.quote(name) + " is already on screen";
        }
        if (component.getParent() != null) {
            // Already part of the UI but hidden, e.g. in another tab: select that tab.
            for (Component c = component; c.getParent() != null; c = c.getParent()) {
                if (c.getParent() instanceof JTabbedPane) {
                    JTabbedPane tabs = (JTabbedPane) c.getParent();
                    tabs.setSelectedComponent(c);
                    return "Bean " + Text.quote(name) + " was in a hidden tab; selected it";
                }
            }
            return "Bean " + Text.quote(name) + " is part of a screen that is not visible; it was not moved";
        }
        JFrame frame = new JFrame("swing2mcp: " + name);
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.getContentPane().add(component);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        return "Opened panel bean " + Text.quote(name) + " in a new frame " + Text.quote(frame.getTitle());
    }
}
