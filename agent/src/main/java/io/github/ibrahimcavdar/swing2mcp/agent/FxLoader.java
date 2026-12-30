package io.github.ibrahimcavdar.swing2mcp.agent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds JavaFX in the application and loads the adapter for it, the package {@code agent.fx}.
 *
 * <p>JavaFX is only looked for among the classes the application has loaded; nothing here loads or starts it.
 * It may come at any time and from any class loader, even twice, so it is looked for before every request and
 * each copy gets an adapter of its own. The adapter is compiled against JavaFX and has to see the
 * application's: its classes are defined by a loader whose parent is the one JavaFX came from.
 *
 * <p>This class, like all of the core, knows the adapter by name only. Without JavaFX in the application no
 * class of the adapter is ever loaded.
 */
public final class FxLoader {

    private static final String CORE = "io.github.ibrahimcavdar.swing2mcp.agent.";
    private static final String ADAPTER = CORE + "fx.";
    private static final String JAVAFX = "javafx.application.Platform";

    private final Instrumentation inst;
    private final RefRegistry refs;
    private final Toolkit.Hosts hosts;
    /** The Platform classes an adapter was made for, or could not be. */
    private final Set<Class<?>> seen = Collections.newSetFromMap(new java.util.IdentityHashMap<Class<?>, Boolean>());
    private volatile String failure;

    FxLoader(Instrumentation inst, RefRegistry refs, Toolkit.Hosts hosts) {
        this.inst = inst;
        this.refs = refs;
        this.hosts = hosts;
    }

    /** Adapters for the copies of JavaFX that were loaded since the last call; usually none. */
    synchronized List<Toolkit> look() {
        List<Toolkit> found = new ArrayList<Toolkit>();
        for (Class<?> type : inst.getAllLoadedClasses()) {
            if (type.getName().equals(JAVAFX) && seen.add(type)) {
                try {
                    found.add(adapter(type));
                } catch (Throwable e) {
                    if (e instanceof VirtualMachineError) {
                        throw (VirtualMachineError) e;
                    }
                    Throwable cause = e instanceof java.lang.reflect.InvocationTargetException ? e.getCause() : e;
                    failure = Text.oneLine(String.valueOf(cause));
                    System.err.println("[swing2mcp] JavaFX adapter failed to start: " + cause);
                }
            }
        }
        return found;
    }

    /** Why the application's JavaFX cannot be served, or null. */
    String failure() {
        return failure;
    }

    private Toolkit adapter(Class<?> platform) throws Exception {
        AdapterLoader loader = new AdapterLoader(platform.getClassLoader(), FxLoader.class.getClassLoader());
        Modules modules = new Modules(inst, loader);
        // Before the adapter touches an internal class: the JVM remembers a refused access for good.
        modules.openJavaFx(platform);
        return (Toolkit) Class.forName(ADAPTER + "FxToolkit", true, loader)
                .getConstructor(RefRegistry.class, Toolkit.Hosts.class, Modules.class)
                .newInstance(refs, hosts, modules);
    }

    /** Defines the adapter's classes itself; the rest of the agent is the one that is already loaded. */
    private static final class AdapterLoader extends ClassLoader {

        private final ClassLoader agent;

        AdapterLoader(ClassLoader javaFx, ClassLoader agent) {
            super(javaFx);
            this.agent = agent;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith(CORE)) {
                return super.loadClass(name, resolve);
            }
            if (!name.startsWith(ADAPTER)) {
                return agent.loadClass(name);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    byte[] bytes = bytes(name);
                    loaded = defineClass(name, bytes, 0, bytes.length, FxLoader.class.getProtectionDomain());
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }

        private byte[] bytes(String name) throws ClassNotFoundException {
            InputStream in = agent.getResourceAsStream(name.replace('.', '/') + ".class");
            if (in == null) {
                throw new ClassNotFoundException(name);
            }
            try {
                try {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buffer = new byte[8192];
                    for (int n; (n = in.read(buffer)) > 0; ) {
                        out.write(buffer, 0, n);
                    }
                    return out.toByteArray();
                } finally {
                    in.close();
                }
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }
    }

    /**
     * Makes packages of named modules (Java 9 and newer) accessible to one adapter, as
     * {@code --add-opens} would. By reflection, for Java 8, where there is nothing to do.
     */
    public static final class Modules {

        private final Instrumentation inst;
        private final Object adapterModule;

        Modules(Instrumentation inst, ClassLoader adapter) throws Exception {
            this.inst = inst;
            Object module = null;
            try {
                module = ClassLoader.class.getMethod("getUnnamedModule").invoke(adapter);
            } catch (NoSuchMethodException e) {
                // Java 8
            }
            this.adapterModule = module;
        }

        /** All packages of the JavaFX modules that came with platform. */
        void openJavaFx(Class<?> platform) throws Exception {
            if (adapterModule == null || !isNamed(moduleOf(platform))) {
                return;
            }
            Object layer = call("java.lang.Module", "getLayer", moduleOf(platform));
            for (Object module : (Set<?>) call("java.lang.ModuleLayer", "modules", layer)) {
                if (String.valueOf(call("java.lang.Module", "getName", module)).startsWith("javafx.")) {
                    open(module, (Set<?>) call("java.lang.Module", "getPackages", module));
                }
            }
        }

        /** The package of a class of the application's, so that its fields can be read. Best effort. */
        public void open(Class<?> type) {
            try {
                int dot = type.getName().lastIndexOf('.');
                if (adapterModule != null && dot > 0 && isNamed(moduleOf(type))) {
                    open(moduleOf(type), Collections.singleton(type.getName().substring(0, dot)));
                }
            } catch (Exception e) {
                // the module cannot be changed: its fields stay unread
            }
        }

        private void open(Object module, Set<?> packages) throws Exception {
            Map<Object, Object> toAdapter = new HashMap<Object, Object>();
            for (Object name : packages) {
                toAdapter.put(name, Collections.singleton(adapterModule));
            }
            for (Method method : Instrumentation.class.getMethods()) {
                if (method.getName().equals("redefineModule")) {
                    method.invoke(inst, module, new HashSet<Object>(), toAdapter, toAdapter, new HashSet<Object>(),
                            new HashMap<Object, Object>());
                }
            }
        }

        private static Object moduleOf(Class<?> type) throws Exception {
            return Class.class.getMethod("getModule").invoke(type);
        }

        private static boolean isNamed(Object module) throws Exception {
            return (Boolean) call("java.lang.Module", "isNamed", module);
        }

        private static Object call(String type, String method, Object target) throws Exception {
            return Class.forName(type).getMethod(method).invoke(target);
        }
    }
}
