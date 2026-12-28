package io.github.ibrahimcavdar.swing2mcp.agent;

import java.lang.management.ManagementFactory;

/**
 * This process's id and start time. A small jlink image may lack the module java.management; it is a
 * Java 9+ image then, and ProcessHandle (reached by reflection, for Java 8) says the same.
 */
final class Jvm {

    private Jvm() {
    }

    static String pid() {
        try {
            String name = ManagementFactory.getRuntimeMXBean().getName();
            int at = name.indexOf('@');
            return at > 0 ? name.substring(0, at) : name;
        } catch (NoClassDefFoundError e) {
            try {
                Class<?> handle = Class.forName("java.lang.ProcessHandle");
                return String.valueOf(handle.getMethod("pid").invoke(handle.getMethod("current").invoke(null)));
            } catch (Exception other) {
                throw new IllegalStateException("cannot tell the process id", other);
            }
        }
    }

    static long startTime() {
        try {
            return ManagementFactory.getRuntimeMXBean().getStartTime();
        } catch (NoClassDefFoundError e) {
            try {
                Class<?> handle = Class.forName("java.lang.ProcessHandle");
                Object info = handle.getMethod("info").invoke(handle.getMethod("current").invoke(null));
                Object start = Class.forName("java.lang.ProcessHandle$Info").getMethod("startInstant").invoke(info);
                Object instant = Class.forName("java.util.Optional").getMethod("get").invoke(start);
                return (Long) Class.forName("java.time.Instant").getMethod("toEpochMilli").invoke(instant);
            } catch (Exception other) {
                return System.currentTimeMillis(); // files written before now count as unchanged
            }
        }
    }
}
