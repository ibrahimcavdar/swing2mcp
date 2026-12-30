package org.codehaus.plexus.classworlds.launcher;

/**
 * Stands for Maven, whose main class has this name: a Java process without windows that starts the
 * application (the command in its arguments) in another process a little later.
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] command) throws Exception {
        Thread.sleep(2000);
        System.exit(new ProcessBuilder(command).inheritIO().start().waitFor());
    }
}
