package io.github.ibrahimcavdar.swing2mcp.test;

import io.github.ibrahimcavdar.swing2mcp.client.Processes;

import java.io.File;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** The command that starts an application's main class in the way the tests run: same Java, same classes. */
final class Launch {

    private Launch() {
    }

    /** mainClass may be null if the tests do not know it; it is then looked up in their class path. */
    static List<String> command(String mainClassName, Class<?> mainClass, String... arguments) {
        List<String> program = new ArrayList<String>();
        program.add(Paths.get(System.getProperty("java.home"), "bin", Processes.isWindows() ? "java.exe" : "java")
                .toString());
        Class<?> type = mainClass != null ? mainClass : find(mainClassName);
        String modulePath = System.getProperty("jdk.module.path");
        String module = type == null ? null : moduleOf(type);
        if (module != null && modulePath != null) {
            program.addAll(Arrays.asList("--module-path", modulePath, "-cp", System.getProperty("java.class.path"),
                    "--module", module + "/" + mainClassName));
        } else {
            String javaFx = javaFxJars();
            String javaFxModules = modulePath == null ? "" : javaFxModules();
            if (javaFxModules.length() > 0) { // the tests have JavaFX there, and not on the class path
                program.addAll(Arrays.asList("--module-path", modulePath, "--add-modules", javaFxModules));
            } else if (javaFx.length() > 0 && extendsApplication(type)) {
                // on the class path Java refuses such a main class: "JavaFX runtime components are missing"
                program.addAll(Arrays.asList("--module-path", javaFx, "--add-modules", "ALL-MODULE-PATH"));
            }
            program.addAll(Arrays.asList("-cp", System.getProperty("java.class.path"), mainClassName));
        }
        program.addAll(Arrays.asList(arguments));
        return program;
    }

    private static Class<?> find(String name) {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        try {
            return Class.forName(name, false, loader != null ? loader : Launch.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            return null; // Java will say so
        } catch (LinkageError e) {
            return null;
        }
    }

    /** The name of the module of a class, or null: none, or Java 8. */
    private static String moduleOf(Class<?> type) {
        try {
            Object module = Class.class.getMethod("getModule").invoke(type);
            return (String) module.getClass().getMethod("getName").invoke(module);
        } catch (Exception e) {
            return null;
        }
    }

    /** The JavaFX modules that the tests run with, separated by commas; "" if there are none. */
    private static String javaFxModules() {
        StringBuilder found = new StringBuilder();
        try {
            Class<?> type = Class.forName("java.lang.ModuleLayer");
            Object layer = type.getMethod("boot").invoke(null);
            for (Object module : (Set<?>) type.getMethod("modules").invoke(layer)) {
                String name = (String) module.getClass().getMethod("getName").invoke(module);
                if (name.startsWith("javafx.")) {
                    found.append(found.length() > 0 ? "," : "").append(name);
                }
            }
        } catch (Exception e) {
            return ""; // Java 8
        }
        return found.toString();
    }

    private static boolean extendsApplication(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (c.getName().equals("javafx.application.Application")) {
                return true;
            }
        }
        return false;
    }

    /**
     * The jars of OpenJFX in the class path, without the empty ones that only stand for those of a platform.
     * Java 8 brings its own JavaFX and has none.
     */
    private static String javaFxJars() {
        StringBuilder found = new StringBuilder();
        if (System.getProperty("java.specification.version", "").startsWith("1.")) {
            return "";
        }
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            File jar = new File(entry);
            if (jar.getName().startsWith("javafx") && jar.getName().endsWith(".jar") && jar.length() > 1000) {
                found.append(found.length() > 0 ? File.pathSeparator : "").append(entry);
            }
        }
        return found.toString();
    }
}
