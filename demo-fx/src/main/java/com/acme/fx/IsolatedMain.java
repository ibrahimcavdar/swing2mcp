package com.acme.fx;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;

/**
 * Starts the application the way a launcher or plug-in host does: the application and JavaFX are loaded
 * by a class loader of their own, not by the system class loader. Only this class is on the class path:
 *
 * <pre>java -cp demo-fx/target/classes com.acme.fx.IsolatedMain demo-fx/target/demo-fx.jar</pre>
 *
 * The manifest of the jar brings the libraries next to it. A Java with JavaFX built in loads JavaFX
 * itself and only the application is isolated. With --second-copy a second JavaFX is loaded by a
 * further loader and fails to start, as when two plug-ins each bring their own (Java 11 or newer).
 */
public class IsolatedMain {

    private static URLClassLoader second;

    public static void main(String[] args) throws Exception {
        URL jar = new File(args[0]).toURI().toURL();
        ClassLoader loader = isolated(jar);
        Thread.currentThread().setContextClassLoader(loader);
        if (args.length > 1 && "--second-copy".equals(args[1])) {
            startSecondCopy(jar);
        }
        Class<?> main = Class.forName("com.acme.fx.Main", true, loader);
        main.getMethod("main", String[].class).invoke(null, (Object) new String[0]);
    }

    private static URLClassLoader isolated(URL jar) {
        // the parent is the platform (or extension) loader: nothing of the class path is visible
        return new URLClassLoader(new URL[]{jar}, ClassLoader.getSystemClassLoader().getParent());
    }

    /** After the first one has started: its native libraries are taken, so this one stays half started. */
    private static void startSecondCopy(URL jar) {
        Thread thread = new Thread(() -> {
            Ui.sleep(Long.getLong("demo.secondCopyDelayMs", 3000L));
            try {
                second = isolated(jar);
                Class<?> platform = Class.forName("javafx.application.Platform", true, second);
                platform.getMethod("startup", Runnable.class).invoke(null, (Runnable) () -> { });
                System.out.println("The second JavaFX started");
            } catch (Throwable e) {
                System.out.println("The second JavaFX did not start: " + (e.getCause() != null ? e.getCause() : e));
            }
        }, "second-javafx");
        thread.setDaemon(true);
        thread.start();
    }
}
