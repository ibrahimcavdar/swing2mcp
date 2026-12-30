package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import javafx.scene.Scene;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Looks up members of JavaFX by name, for {@link FxInternals} and {@link FxDragsInternals}, and keeps the
 * list of those that this version does not have. Such a member can be used like any other, but every use throws an
 * error that names the feature and the member.
 */
final class FxMembers {

    private final Map<String, String> missing = Collections.synchronizedMap(new TreeMap<String, String>());

    /** "mouse input: no TKSceneListener.mouseEvent", one entry per member. */
    List<String> missing() {
        List<String> all = new ArrayList<String>();
        synchronized (missing) {
            for (Map.Entry<String, String> e : missing.entrySet()) {
                all.add(e.getValue() + ": no " + e.getKey());
            }
        }
        return all;
    }

    static Class<?> type(String name) {
        try {
            return Class.forName(name, false, Scene.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            return null; // whoever looks for a member of it reports that
        } catch (LinkageError e) {
            return null;
        }
    }

    static boolean has(Class<?> owner, String method, int parameters) {
        for (Method m : owner == null ? new Method[0] : owner.getDeclaredMethods()) {
            if (m.getName().equals(method) && m.getParameterTypes().length == parameters) {
                return true;
            }
        }
        return false;
    }

    /** The first field that exists of the pairs (class, name). */
    Member field(String feature, Object... candidates) {
        for (int i = 0; i < candidates.length; i += 2) {
            Class<?> owner = (Class<?>) candidates[i];
            if (owner != null) {
                try {
                    return usable(owner.getDeclaredField((String) candidates[i + 1]), owner, feature);
                } catch (NoSuchFieldException e) {
                    // the next name
                }
            }
        }
        return absent(feature, candidates);
    }

    /** The first method with so many parameters that exists of the pairs (class, name). */
    Member method(String feature, int parameters, Object... candidates) {
        for (int i = 0; i < candidates.length; i += 2) {
            Class<?> owner = (Class<?>) candidates[i];
            for (Method m : owner == null ? new Method[0] : owner.getDeclaredMethods()) {
                if (m.getName().equals(candidates[i + 1]) && m.getParameterTypes().length == parameters
                        && !m.isBridge()) {
                    return usable(m, owner, feature);
                }
            }
        }
        return absent(feature, candidates);
    }

    Member constructor(String feature, Class<?> owner, Class<?>... parameters) {
        try {
            if (owner != null) {
                return usable(owner.getDeclaredConstructor(parameters), owner, feature);
            }
        } catch (NoSuchMethodException e) {
            // absent
        }
        return absent(feature, owner, "constructor");
    }

    private Member usable(AccessibleObject found, Class<?> owner, String feature) {
        String name = owner.getSimpleName() + "."
                + (found instanceof Constructor ? "constructor" : ((java.lang.reflect.Member) found).getName());
        try {
            found.setAccessible(true);
            return new Member(found, owner, name, feature);
        } catch (RuntimeException e) { // InaccessibleObjectException: the module could not be opened
            missing.put(name + " (" + e.getClass().getSimpleName() + ")", feature);
            return new Member(null, null, name, feature);
        }
    }

    private Member absent(String feature, Object... candidates) {
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < candidates.length; i += 2) {
            Class<?> owner = (Class<?>) candidates[i];
            names.append(i > 0 ? " or " : "").append(owner == null ? "(missing class)" : owner.getSimpleName())
                    .append('.').append(candidates[i + 1]);
        }
        missing.put(names.toString(), feature);
        return new Member(null, null, names.toString(), feature);
    }

    /** A field, method or constructor, or the note that this runtime has none. */
    static final class Member {
        private final AccessibleObject found;
        private final Class<?> owner;
        private final String name;
        private final String feature;

        private Member(AccessibleObject found, Class<?> owner, String name, String feature) {
            this.found = found;
            this.owner = owner;
            this.name = name;
            this.feature = feature;
        }

        boolean found() {
            return found != null;
        }

        boolean isMemberOf(Object target) {
            return owner != null && owner.isInstance(target);
        }

        boolean of(Class<?> type) {
            return owner != null && owner == type;
        }

        /** Throws, naming what is missing, if this JavaFX does not have it. */
        AccessibleObject needed() {
            if (found == null) {
                throw new IllegalArgumentException("Not possible with this version of JavaFX ("
                        + System.getProperty("javafx.runtime.version", "unknown") + "): " + feature + " needs "
                        + name + ", which it does not have");
            }
            return found;
        }

        Object get(Object target) {
            try {
                return ((Field) needed()).get(target);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }

        void set(Object target, Object value) {
            try {
                ((Field) needed()).set(target, value);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }

        /** What the application's own code throws inside comes out as it is, here and in {@link #create}. */
        Object call(Object target, Object... args) {
            try {
                return ((Method) needed()).invoke(target, args);
            } catch (InvocationTargetException e) {
                throw thrown(e);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }

        Object create(Object... args) {
            try {
                return ((Constructor<?>) needed()).newInstance(args);
            } catch (InvocationTargetException e) {
                throw thrown(e);
            } catch (InstantiationException e) {
                throw new IllegalStateException(e);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }

        private static RuntimeException thrown(InvocationTargetException e) {
            if (e.getCause() instanceof Error) {
                throw (Error) e.getCause();
            }
            return e.getCause() instanceof RuntimeException ? (RuntimeException) e.getCause()
                    : new IllegalStateException(e.getCause());
        }
    }
}
