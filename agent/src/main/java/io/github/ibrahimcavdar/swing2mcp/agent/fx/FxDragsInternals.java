package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import io.github.ibrahimcavdar.swing2mcp.agent.Text;
import io.github.ibrahimcavdar.swing2mcp.agent.fx.FxMembers.Member;

import javafx.geometry.Point2D;
import javafx.scene.Scene;
import javafx.scene.input.Clipboard;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.util.Pair;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.Serializable;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The part of {@link FxInternals} that only drag needs: the gesture of a scene, the listeners through which
 * the window system reports a drag, and a dragboard without a window system behind it. All on the JavaFX
 * thread.
 */
final class FxDragsInternals {

    private static final FxMembers MEMBERS = new FxMembers();
    private static final String FEATURE = "dragging";

    private static final Class<?> GESTURE = FxMembers.type("javafx.scene.Scene$DnDGesture");
    private static final Class<?> GLASS_SCENE = FxMembers.type("com.sun.javafx.tk.quantum.GlassScene");
    private static final Class<?> DROP_LISTENER = FxMembers.type("com.sun.javafx.tk.TKDropTargetListener");
    private static final Class<?> SOURCE_LISTENER = FxMembers.type("javafx.scene.Scene$DragSourceListener");
    private static final Class<?> PEER = FxMembers.type("com.sun.javafx.tk.TKClipboard");
    private static final Class<?> QUANTUM_CLIPBOARD = FxMembers.type("com.sun.javafx.tk.quantum.QuantumClipboard");

    private static final Member SCENE_PEER = MEMBERS.field(FEATURE, Scene.class, "peer", Scene.class, "impl_peer");
    private static final Member GESTURE_OF = MEMBERS.field(FEATURE, Scene.class, "dndGesture");
    private static final Member GESTURE_DRAGBOARD = MEMBERS.field(FEATURE, GESTURE, "dragboard");
    private static final Member GESTURE_MODES = MEMBERS.field(FEATURE, GESTURE, "sourceTransferModes");
    private static final Member GESTURE_TARGET = MEMBERS.field(FEATURE, GESTURE, "potentialTarget");
    private static final Member CONTENT_PUT = MEMBERS.field(FEATURE, Clipboard.class, "contentPut");
    private static final Member DRAGBOARD = MEMBERS.constructor(FEATURE, Dragboard.class, PEER);
    private static final Member DROPS_OF = MEMBERS.field(FEATURE, GLASS_SCENE, "dropTargetListener");
    private static final Member ENTER = MEMBERS.method(FEATURE, 6, DROP_LISTENER, "dragEnter");
    private static final Member OVER = MEMBERS.method(FEATURE, 5, DROP_LISTENER, "dragOver");
    private static final Member EXIT = MEMBERS.method(FEATURE, 4, DROP_LISTENER, "dragExit");
    private static final Member DROP = MEMBERS.method(FEATURE, 5, DROP_LISTENER, "drop");
    private static final Member SOURCE = MEMBERS.constructor(FEATURE, SOURCE_LISTENER, Scene.class);
    private static final Member END = MEMBERS.method(FEATURE, 5, SOURCE_LISTENER, "dragDropEnd");

    private FxDragsInternals() {
    }

    /** What this JavaFX lacks for dragging, or null. If something is missing, no move with a button down may be sent. */
    static String missing() {
        return MEMBERS.missing().isEmpty() ? null : MEMBERS.missing().toString();
    }

    // ---------------------------------------------------------------- the dragboard

    /**
     * Gives the gesture that began with the last press in a scene a dragboard of ours. The scene uses the one
     * that is there when the application starts a drag, and JavaFX can hand only its own kind to the window
     * system, so with ours no drag of the window system can start, whatever else happens. Returns the gesture.
     */
    static Object prepare(Scene scene) {
        Object gesture = gesture(scene);
        if (gesture != null && boardOf((Dragboard) GESTURE_DRAGBOARD.get(gesture)) == null) {
            GESTURE_DRAGBOARD.set(gesture, DRAGBOARD.create(new Board().peer));
        }
        return gesture;
    }

    /** What a button that is down in a scene has begun, or null. */
    static Object gesture(Scene scene) {
        return GESTURE_OF.get(scene);
    }

    /** What the application would have dragged now, if it put anything on our dragboard; else null. */
    static Board offered(Object gesture) {
        Dragboard dragboard = gesture == null ? null : (Dragboard) GESTURE_DRAGBOARD.get(gesture);
        if (dragboard == null || !(Boolean) CONTENT_PUT.get(dragboard)) {
            return null;
        }
        Board board = boardOf(dragboard);
        if (board != null) {
            board.offered = EnumSet.copyOf((Set<TransferMode>) GESTURE_MODES.get(gesture));
        }
        return board;
    }

    /** Takes the note off the dragboard that there is something to drag; what is on it stays. */
    static void clear(Object gesture) {
        Dragboard dragboard = gesture == null ? null : (Dragboard) GESTURE_DRAGBOARD.get(gesture);
        if (dragboard != null) {
            dragboard.clear();
        }
    }

    private static final Member PEER_OF = MEMBERS.field(FEATURE, Clipboard.class, "peer");

    private static Board boardOf(Dragboard dragboard) {
        Object peer = dragboard == null ? null : PEER_OF.get(dragboard);
        InvocationHandler handler = peer != null && Proxy.isProxyClass(peer.getClass())
                ? Proxy.getInvocationHandler(peer) : null;
        return handler instanceof Board ? (Board) handler : null;
    }

    /** The inside of a dragboard: what the application puts on it and, once it is on its way, what a target gets. */
    static final class Board implements InvocationHandler {

        final Object peer = Proxy.newProxyInstance(PEER.getClassLoader(), new Class<?>[]{PEER}, this);
        final Map<DataFormat, Object> data = new LinkedHashMap<DataFormat, Object>();
        Set<TransferMode> offered = EnumSet.noneOf(TransferMode.class);
        private boolean onItsWay;
        private Object view;
        private double viewX;
        private double viewY;

        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            if (name.equals("putContent")) {
                return put((Pair<?, ?>[]) args[0]);
            }
            if (name.equals("getContent")) {
                Object found = data.get(args[0]);
                return found == null && onItsWay && args[0] == DataFormat.FILES ? Collections.emptyList() : found;
            }
            if (name.equals("hasContent")) {
                return data.containsKey(args[0]);
            }
            if (name.equals("getContentTypes")) {
                return new HashSet<DataFormat>(data.keySet());
            }
            if (name.equals("getTransferModes")) {
                return EnumSet.copyOf(offered);
            }
            if (name.equals("setDragView")) {
                view = args[0];
            } else if (name.equals("getDragView")) {
                return view;
            } else if (name.equals("setDragViewOffsetX")) {
                viewX = (Double) args[0];
            } else if (name.equals("getDragViewOffsetX")) {
                return viewX;
            } else if (name.equals("setDragViewOffsetY")) {
                viewY = (Double) args[0];
            } else if (name.equals("getDragViewOffsetY")) {
                return viewY;
            } else if (name.equals("hashCode")) {
                return System.identityHashCode(proxy);
            } else if (name.equals("equals")) {
                return proxy == args[0];
            } else if (name.equals("toString")) {
                return "swing2mcp dragboard";
            }
            return null; // the rest sets something that matters only to the window system
        }

        private boolean put(Pair<?, ?>[] content) {
            for (Pair<?, ?> pair : content) {
                if (pair.getKey() == null || pair.getValue() == null) {
                    throw new NullPointerException("Clipboard.putContent: null "
                            + (pair.getKey() == null ? "data format" : "data"));
                }
            }
            for (Pair<?, ?> pair : content) {
                data.put((DataFormat) pair.getKey(), pair.getValue());
            }
            return content.length > 0;
        }

        /**
         * What JavaFX does when the drag leaves the source: a target, also in the same window, never gets the
         * objects of the source but what comes out of their serialization. Throws IllegalArgumentException, as
         * JavaFX does, for data that cannot be dragged.
         */
        void send() {
            onItsWay = true;
            for (Map.Entry<DataFormat, Object> entry : new ArrayList<Map.Entry<DataFormat, Object>>(data.entrySet())) {
                DataFormat format = entry.getKey();
                Object value = entry.getValue();
                if (format == DataFormat.FILES) {
                    List<File> files = new ArrayList<File>();
                    for (Object file : (List<?>) value) {
                        files.add(((File) file).getAbsoluteFile());
                    }
                    if (files.isEmpty()) {
                        data.remove(format);
                    } else {
                        data.put(format, files);
                    }
                } else if (format != DataFormat.IMAGE && format != DataFormat.URL && format != DataFormat.RTF
                        && !(value instanceof String && (format == DataFormat.PLAIN_TEXT || format == DataFormat.HTML))) {
                    data.put(format, received(sent(value, format)));
                }
            }
        }
    }

    private static ByteBuffer sent(Object value, DataFormat format) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (value instanceof Serializable) {
                ObjectOutputStream out = new ObjectOutputStream(bytes);
                out.writeObject(value);
                out.close();
            } else if (value instanceof InputStream) {
                InputStream in = (InputStream) value;
                try {
                    for (int b = in.read(); b != -1; b = in.read()) {
                        bytes.write(b);
                    }
                } finally {
                    in.close();
                }
            } else if (value instanceof ByteBuffer) {
                return (ByteBuffer) value;
            } else {
                throw new IllegalArgumentException("Only serializable objects or ByteBuffer can be used as data "
                        + "with data format " + format);
            }
            return ByteBuffer.wrap(bytes.toByteArray());
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not serialize the data", e);
        }
    }

    /** Newer updates give a target nothing but strings, everything else as bytes, unless this property is set. */
    private static final boolean ONLY_STRINGS = FxMembers.has(QUANTUM_CLIPBOARD, "readObjectFiltered", 1)
            && !Boolean.getBoolean("javafx.dnd.deserializeObjectGraph");

    private static Object received(ByteBuffer bytes) {
        if (!bytes.hasArray()) {
            return bytes;
        }
        try {
            ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.array())) {
                protected Class<?> resolveClass(ObjectStreamClass type) throws IOException, ClassNotFoundException {
                    if (ONLY_STRINGS) {
                        throw new ClassNotFoundException(type.getName());
                    }
                    return Class.forName(type.getName(), false, Thread.currentThread().getContextClassLoader());
                }
            };
            try {
                Object value = in.readObject();
                return ONLY_STRINGS && !(value instanceof String) ? bytes : value;
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return bytes;
        } catch (ClassNotFoundException e) {
            return bytes;
        }
    }

    // ---------------------------------------------------------------- the way to the target

    /** The drag comes into a scene: dragEntered, dragOver. Returns the mode the application accepts, or null. */
    static TransferMode enter(Scene scene, Point2D at, Point2D screen, TransferMode mode, Board board) {
        return (TransferMode) ENTER.call(drops(scene), at.getX(), at.getY(), screen.getX(), screen.getY(), mode,
                board.peer);
    }

    static TransferMode over(Scene scene, Point2D at, Point2D screen, TransferMode mode) {
        return (TransferMode) OVER.call(drops(scene), at.getX(), at.getY(), screen.getX(), screen.getY(), mode);
    }

    static void exit(Scene scene) {
        EXIT.call(drops(scene), 0.0, 0.0, 0.0, 0.0);
    }

    /** Returns the mode in which the target took the data, or null if it did not. */
    static TransferMode drop(Scene scene, Point2D at, Point2D screen, TransferMode mode) {
        return (TransferMode) DROP.call(drops(scene), at.getX(), at.getY(), screen.getX(), screen.getY(), mode);
    }

    /** Tells the source how it ended (dragDone; null: nothing was dropped), and the scene that the gesture is over. */
    static void end(Scene scene, TransferMode mode) {
        END.call(SOURCE.create(scene), 0.0, 0.0, 0.0, 0.0, mode);
    }

    /** What accepted the drag at its last place in a scene, usually a node, or null. */
    static Object acceptor(Scene scene) {
        Object gesture = gesture(scene);
        return gesture == null ? null : GESTURE_TARGET.get(gesture);
    }

    private static Object drops(Scene scene) {
        return DROPS_OF.get(SCENE_PEER.get(scene));
    }

    /** The names of data formats as a user of the application would say them: "text, files". */
    static String names(Set<DataFormat> formats) {
        StringBuilder sb = new StringBuilder();
        for (DataFormat format : formats) {
            sb.append(sb.length() > 0 ? ", " : "").append(format == DataFormat.PLAIN_TEXT ? "text"
                    : format == DataFormat.FILES ? "files" : format == DataFormat.IMAGE ? "image"
                    : format == DataFormat.URL ? "URL" : format == DataFormat.HTML ? "HTML"
                    : format == DataFormat.RTF ? "RTF" : Text.quote(format.getIdentifiers().iterator().next(), 60));
        }
        return sb.toString();
    }
}
