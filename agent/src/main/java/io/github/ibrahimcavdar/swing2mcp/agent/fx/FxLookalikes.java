package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Controls that are none of JavaFX's own, but that a user takes for one: the text areas of RichTextFX, in which
 * most JavaFX applications show code, and on/off switches as in ControlsFX. Known by the methods they offer, so
 * no library is referred to. All on the JavaFX thread.
 */
final class FxLookalikes {

    private static final ClassValue<FxLookalikes> KNOWN = new ClassValue<FxLookalikes>() {
        @Override
        protected FxLookalikes computeValue(Class<?> type) {
            return new FxLookalikes(type);
        }
    };

    private final Method getText;
    private final Method isEditable;
    private final Method selectRange;
    private final Method replaceText;
    private final Method appendText;
    private final Method isSelected;

    private FxLookalikes(Class<?> type) {
        boolean own = !FxNaming.isPlatformClass(type) && !TextInputControl.class.isAssignableFrom(type)
                && !ButtonBase.class.isAssignableFrom(type);
        if (own) {
            FxNaming.open(type);
        }
        getText = own ? method(type, "getText", String.class) : null;
        isEditable = own ? method(type, "isEditable", boolean.class) : null;
        selectRange = own ? method(type, "selectRange", void.class, int.class, int.class) : null;
        replaceText = own ? method(type, "replaceText", void.class, String.class) : null;
        appendText = own ? method(type, "appendText", void.class, String.class) : null;
        // a cell has isSelected() too, but nothing to set it with
        isSelected = own && Labeled.class.isAssignableFrom(type) && method(type, "setSelected", void.class, boolean.class)
                != null ? method(type, "isSelected", boolean.class) : null;
    }

    private static Method method(Class<?> type, String name, Class<?> result, Class<?>... parameters) {
        try {
            Method method = type.getMethod(name, parameters);
            if (method.getReturnType() != result) {
                return null;
            }
            method.setAccessible(true); // a public method of a class that may not be public
            return method;
        } catch (NoSuchMethodException e) {
            return null;
        } catch (LinkageError e) {
            return null;
        } catch (RuntimeException e) {
            return null; // InaccessibleObjectException: a module that could not be opened
        }
    }

    private static Object call(Method method, Node node, Object... arguments) {
        try {
            return method.invoke(node, arguments);
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof RuntimeException ? (RuntimeException) e.getCause()
                    : new IllegalStateException(e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- text

    static boolean isTextArea(Node node) {
        FxLookalikes known = KNOWN.get(node.getClass());
        return known.getText != null && known.isEditable != null && known.selectRange != null
                && known.replaceText != null && known.appendText != null;
    }

    /** Whether node is a text component, JavaFX's own or one that looks like it: the methods below take those. */
    static boolean isText(Node node) {
        return node instanceof TextInputControl || node != null && isTextArea(node);
    }

    /** The whole text, "" for none. */
    static String text(Node node) {
        String text = node instanceof TextInputControl ? ((TextInputControl) node).getText()
                : (String) call(KNOWN.get(node.getClass()).getText, node);
        return text == null ? "" : text;
    }

    static boolean isEditable(Node node) {
        return node instanceof TextInputControl ? ((TextInputControl) node).isEditable()
                : (Boolean) call(KNOWN.get(node.getClass()).isEditable, node);
    }

    static void selectAll(Node node) {
        if (node instanceof TextInputControl) {
            ((TextInputControl) node).selectAll();
        } else {
            call(KNOWN.get(node.getClass()).selectRange, node, 0, text(node).length());
        }
    }

    static void caretToEnd(Node node) {
        if (node instanceof TextInputControl) {
            ((TextInputControl) node).positionCaret(((TextInputControl) node).getLength());
        } else {
            int end = text(node).length();
            call(KNOWN.get(node.getClass()).selectRange, node, end, end);
        }
    }

    static void set(Node node, String text, boolean append) {
        if (node instanceof TextInputControl) {
            TextInputControl field = (TextInputControl) node;
            if (append) {
                field.appendText(text);
                field.positionCaret(field.getLength());
            } else {
                field.setText(text);
            }
        } else {
            FxLookalikes known = KNOWN.get(node.getClass());
            call(append ? known.appendText : known.replaceText, node, text);
        }
    }

    // ---------------------------------------------------------------- switches

    /** Whether an on/off switch is on; null for everything that is none. */
    static Boolean selected(Node node) {
        Method isSelected = KNOWN.get(node.getClass()).isSelected;
        return isSelected == null ? null : (Boolean) call(isSelected, node);
    }

    /** The point of a switch that takes the click: where it moves, not the text beside it. null for all others. */
    static Point2D switchPoint(Node node) {
        Node part = selected(node) == null ? null : node.lookup(".thumb-area");
        if (part == null) {
            return null;
        }
        Bounds area = part.getLayoutBounds();
        return node.sceneToLocal(part.localToScene((area.getMinX() + area.getMaxX()) / 2,
                (area.getMinY() + area.getMaxY()) / 2));
    }
}
