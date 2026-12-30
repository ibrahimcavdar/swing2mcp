package io.github.ibrahimcavdar.swing2mcp.agent;

import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * One UI toolkit of the application, at the level of the agent's endpoints. Refs, locators, waiting, request
 * handling and hot reload of the bytes are the core's; what is on screen and how it is used are the toolkit's.
 * "On the UI thread" means the caller runs the method through {@link #call}; the others are called on a request
 * thread and go to the UI thread themselves. Request parameters are those of {@link AgentServer}'s endpoints.
 *
 * <p>Mixed applications: a toolkit leaves an {@link Outline#slot slot} where it shows content of another one,
 * the other one writes it ({@link #snapshot}, {@link #entries}), and before an action on such content it asks
 * whether the host can take input ({@link Hosts}). Neither UI thread ever waits for the other.
 */
public interface Toolkit extends Waiting.UiThread {

    /** The whole snapshot of an application that shows nothing. */
    String NO_WINDOWS = "(no visible windows)\n";

    /** {@link #front}: nothing shown, a window, the active window, an open modal dialog. */
    int NOTHING = 0;
    int WINDOW = 1;
    int ACTIVE = 2;
    int MODAL = 3;

    /** For a toolkit whose content may be shown inside another one's component. */
    interface Hosts {
        /**
         * From a request thread: throws {@link Waiting.NotReady} while content, or the component that shows it,
         * cannot take input (disabled, hidden, behind a modal dialog); asks {@link Toolkit#checkHost} of all.
         */
        void check(Object content, long timeoutMs) throws Exception;

        /** From a request thread, right before an action on content: {@link Toolkit#enterHost}. */
        void enter(Object content, int[] at, boolean focus, long timeoutMs) throws Exception;

        /** From a request thread: {@link Toolkit#focusIn} of the toolkit whose content it is; null if unknown. */
        String focusIn(Object content);

        /** Whether another toolkit takes part too, so that a dialog of one does not block "the other windows". */
        boolean shared();
    }

    /**
     * Whether the application uses this toolkit, so that it takes part in requests. Called on any thread and
     * must not block; asked only when there is more than one toolkit. With none present, the first one serves.
     */
    boolean present();

    /**
     * Whether an object that has a ref is one of this toolkit's. It has to claim every object it gives a ref
     * to or puts into a slot, also those that are no components (menu items, tabs, its own handles).
     */
    boolean owns(Object element);

    /** Whether instances of a class are this toolkit's windows or components (hot reload, Spring beans). */
    boolean isElementClass(Class<?> type);

    /** Whether a class belongs to the JDK or the toolkit, so that the object search does not read its fields. */
    boolean isPlatformClass(Class<?> type);

    /** Asks the UI thread, without waiting for it, to record its uncaught exceptions; before every request. */
    void watchErrors();

    /** On the UI thread: the quoted titles of the windows shown, comma separated, or "". */
    String windowTitles();

    /** On the UI thread: the modal dialog that blocks input, or null. */
    Object modal();

    /** On the UI thread: how much this toolkit is in front, {@link #NOTHING} to {@link #MODAL}. */
    int front();

    /** On the UI thread: the window that keys and menu paths without a target go to, or null. */
    Object keyWindow();

    /** On the UI thread: whether element is a window, as the snapshot's window parameter needs. */
    boolean isWindow(Object element);

    /**
     * On the UI thread: the snapshot of all windows (root null), of one window, or of the content of this
     * toolkit that another one shows (focused: see {@link Outline#slot}); maxRows null is the default.
     */
    Outline snapshot(Object root, boolean focused, Integer maxRows, boolean expandMenus);

    /** On the UI thread: as {@link #snapshot}, with everything a locator can find, items of closed menus too. */
    Outline entries(Object root);

    /** On the UI thread: if a component here shows content and cannot take input, throws {@link Waiting.NotReady}. */
    void checkHost(Object content);

    /**
     * From a request thread: as {@link #checkHost}; with at, the x and y of a point of the
     * content in the component, that point is also scrolled into view and must not be covered. With focus, the component
     * then has the keyboard focus, as if the user had clicked the content; an error if it cannot get it.
     */
    void enterHost(Object content, int[] at, boolean focus, long timeoutMs) throws Exception;

    /** On the UI thread: what has the keyboard inside this toolkit's content that another one shows, for messages; or null. */
    String focusIn(Object content);

    /** From a request thread, before another toolkit draws an image: has the content it shows of others painted anew. */
    void refresh() throws Exception;

    /** On the UI thread: the whole text of a text component that is no password field, else null. */
    String exactText(Object element);

    /** On the UI thread: rows, items or nodes of a component, paged. */
    String read(Object element, Map<String, String> params);

    /** On the UI thread: what one table cell shows. */
    String cell(Object element, Map<String, String> params);

    /** From a request thread: an image of element (ref is what the caller named), or of the front window if null. */
    BufferedImage screenshot(Object element, String ref) throws Exception;

    Result click(Map<String, String> params) throws Exception;

    Result hover(Map<String, String> params) throws Exception;

    Result type(Map<String, String> params) throws Exception;

    Result select(Map<String, String> params) throws Exception;

    Result pressKey(Map<String, String> params) throws Exception;

    Result expand(Map<String, String> params) throws Exception;

    Result selectMenu(Map<String, String> params) throws Exception;

    Result drag(Map<String, String> params) throws Exception;

    Result handleDialog(Map<String, String> params) throws Exception;

    /** What beans it can open, for messages: "Swing window or panel". */
    String beanWords();

    /** For the bean list: what kind of window or component a class of {@link #isElementClass} is. */
    String beanKind(Class<?> type);

    /** Whether a bean is on screen now. */
    boolean isShowing(Object bean);

    /** Shows a window or component bean; bean creates or looks it up and must be called on the UI thread. */
    Result openBean(String name, Callable<Object> bean) throws Exception;

    /** On the UI thread: where the search for objects the application holds (a Spring context) starts. */
    List<Object> searchRoots();

    /** On the UI thread: the objects the toolkit keeps inside one, e.g. a container's components. */
    List<Object> searchChildren(Object object);

    /** The method that builds a screen of this class besides its constructors, or null. */
    Method initMethod(Class<?> type);

    /**
     * After classes were redefined: rebuilds the screens that are instances of types, and those in explicit,
     * adding a line per screen to rebuilt, and repaints. The result's message starts with description.
     */
    Result rebuild(String description, Set<Class<?>> types, List<Object> explicit, List<String> rebuilt)
            throws Exception;
}
