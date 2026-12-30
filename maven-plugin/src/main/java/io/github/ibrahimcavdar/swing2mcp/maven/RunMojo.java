package io.github.ibrahimcavdar.swing2mcp.maven;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Execute;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/**
 * Compiles the project and starts the application with the swing2mcp agent, so AI tools can
 * see and use it. The project's own jar and code are not changed: the agent is only present
 * in this run.
 *
 * <pre>
 *   mvn swing2mcp:run
 *   mvn swing2mcp:run -Dswing2mcp.javaHome=/path/to/jdk8
 *   mvn swing2mcp:run -Dswing2mcp.jar=target/app.jar
 *   mvn swing2mcp:run -Dswing2mcp.classesDirs=../core/target/classes,../ui/target/classes
 * </pre>
 *
 * A JavaFX project is started as {@code javafx:run} of the javafx-maven-plugin does: a main class given as
 * {@code module/class} on the module path, and one that extends {@code Application} with the project's JavaFX
 * as modules, because Java refuses to start it otherwise. The options and arguments configured for that plugin
 * are passed on. On Java 8, which has no modules, both run on the class path with the JavaFX of that Java, without
 * the options that Java 8 does not know.
 */
@Mojo(name = "run", requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true)
@Execute(phase = LifecyclePhase.COMPILE)
public class RunMojo extends AbstractMojo {

    /** Beyond this length the classpath goes into a manifest-only jar (Windows command-line limit). */
    private static final int MAX_INLINE_CLASSPATH = 8000;

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Parameter(defaultValue = "${plugin.artifactMap}", readonly = true, required = true)
    private Map<String, Artifact> pluginArtifacts;

    /**
     * Main class, or module/class to start it on the module path. If not set, the mainClass configured for
     * another plugin (jar, assembly, exec, javafx...) is used.
     */
    @Parameter(property = "swing2mcp.mainClass")
    private String mainClass;

    /** Run this jar with {@code java -jar} instead of the project classpath. */
    @Parameter(property = "swing2mcp.jar")
    private File jar;

    /** JDK or JRE that runs the application, e.g. a Java 8 home. Default: the JVM running Maven. */
    @Parameter(property = "swing2mcp.javaHome")
    private File javaHome;

    /** Extra JVM options, separated by spaces, e.g. {@code -Xmx1g -Dprofile=dev}. */
    @Parameter(property = "swing2mcp.jvmArgs")
    private String jvmArgs;

    /** Program arguments, separated by spaces. */
    @Parameter(property = "swing2mcp.args")
    private String args;

    /**
     * Class directories of other modules, separated by commas, put on the classpath before the jars.
     * In a multi-module project the application then runs the modules' freshly compiled classes
     * instead of their installed jars, and {@code hot_reload} picks up changes in those modules
     * without a {@code classesDir}. Relative paths are resolved against the project directory.
     */
    @Parameter(property = "swing2mcp.classesDirs")
    private String classesDirs;

    @Parameter(property = "swing2mcp.workingDirectory", defaultValue = "${project.basedir}")
    private File workingDirectory;

    /** Set to false to run the application without the agent. */
    @Parameter(property = "swing2mcp.agent", defaultValue = "true")
    private boolean agent;

    @Override
    public void execute() throws MojoExecutionException {
        List<String> command = new ArrayList<String>();
        command.add(Jvm.javaExecutable(javaHome).getPath());
        if (agent) {
            command.add("-javaagent:" + Jvm.pluginArtifact(pluginArtifacts, "swing2mcp-agent").getPath());
        }
        command.addAll(split(jvmArgs));
        String description;
        if (jar != null) {
            if (classesDirs != null) {
                getLog().warn("swing2mcp: classesDirs is ignored with swing2mcp.jar (java -jar uses the jar's own classpath)");
            }
            command.add("-jar");
            command.add(jar.getAbsolutePath());
            description = jar.getName();
        } else {
            String main = mainClass != null ? mainClass : findMainClass();
            Xpp3Dom javaFxRun = javaFxRun(main);
            command.addAll(optionsOf(javaFxRun));
            command.addAll(launchOptions(main));
            Xpp3Dom configured = javaFxRun == null ? null : javaFxRun.getChild("commandlineArgs");
            if (args == null && configured != null) {
                command.addAll(splitQuoted(configured.getValue()));
            }
            description = main;
        }
        command.addAll(split(args));

        getLog().info("swing2mcp: starting " + description + (agent ? " with the agent" : " without the agent"));
        getLog().debug("swing2mcp: " + command);
        if (agent) {
            getLog().info("swing2mcp: AI tools can connect through the swing2mcp MCP server (see mvn swing2mcp:setup)");
        }
        run(command);
    }

    private void run(List<String> command) throws MojoExecutionException {
        final Process process;
        try {
            process = new ProcessBuilder(command).directory(workingDirectory).inheritIO().start();
        } catch (IOException e) {
            throw new MojoExecutionException("Cannot start " + command.get(0), e);
        }
        // Ctrl+C on Maven must not leave the application running.
        Thread stopper = new Thread(new Runnable() {
            public void run() {
                process.destroy();
            }
        }, "swing2mcp-stop");
        Runtime.getRuntime().addShutdownHook(stopper);
        try {
            int exit = process.waitFor();
            if (exit != 0) {
                throw new MojoExecutionException("Application exited with code " + exit);
            }
        } catch (InterruptedException e) {
            process.destroy();
            Thread.currentThread().interrupt();
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(stopper);
            } catch (IllegalStateException ignored) {
                // JVM is already shutting down
            }
        }
    }

    /** The class path or module path, and the main class. */
    private List<String> launchOptions(String main) throws MojoExecutionException {
        List<String> elements = new ArrayList<String>(extraClassesDirs());
        try {
            elements.addAll(project.getRuntimeClasspathElements());
        } catch (Exception e) {
            throw new MojoExecutionException("Cannot resolve the runtime classpath", e);
        }
        boolean java8 = isJava8();
        int slash = main.indexOf('/');
        List<String> options = new ArrayList<String>();
        if (slash > 0 && !java8) {
            // everything is on the class path as well: that is where what no module asks for is found
            options.addAll(Arrays.asList("--module-path", join(elements, File.pathSeparator),
                    "-cp", classpath(elements), "--module", main));
            return shortened(options);
        }
        String mainClassName = main.substring(slash + 1);
        List<String> javaFx = java8 ? new ArrayList<String>() : javaFxJars();
        if (!javaFx.isEmpty() && extendsApplication(mainClassName, elements)) {
            options.addAll(Arrays.asList("--module-path", join(javaFx, File.pathSeparator),
                    "--add-modules", "ALL-MODULE-PATH"));
        }
        options.addAll(Arrays.asList("-cp", classpath(elements), mainClassName));
        return options;
    }

    private boolean isJava8() {
        return Jvm.majorVersion(javaHome != null ? javaHome : new File(System.getProperty("java.home"))) == 8;
    }

    /** How the javafx-maven-plugin is configured to run this main class, or null. */
    private Xpp3Dom javaFxRun(String main) {
        Plugin plugin = project.getPlugin("org.openjfx:javafx-maven-plugin");
        if (plugin == null) {
            return null;
        }
        org.apache.maven.model.PluginExecution execution = plugin.getExecutionsAsMap().get("default-cli");
        Xpp3Dom run = Xpp3Dom.mergeXpp3Dom(
                execution == null || execution.getConfiguration() == null ? null
                        : new Xpp3Dom((Xpp3Dom) execution.getConfiguration()), (Xpp3Dom) plugin.getConfiguration());
        String configured = findElement(run, "mainClass");
        return configured == null || configured.equals(main) ? run : null;
    }

    private List<String> optionsOf(Xpp3Dom javaFxRun) throws MojoExecutionException {
        Xpp3Dom options = javaFxRun == null ? null : javaFxRun.getChild("options");
        List<String> result = new ArrayList<String>();
        List<String> unknown = new ArrayList<String>();
        boolean java8 = isJava8();
        boolean value = false;
        for (Xpp3Dom child : options == null ? new Xpp3Dom[0] : options.getChildren()) {
            String option = child.getValue() == null ? "" : child.getValue().trim();
            if (option.length() == 0) {
                continue;
            }
            // Java 8 has no option with two dashes; its value may be an option of its own here
            boolean skip = java8 && (option.startsWith("--") || value && !option.startsWith("-"));
            value = java8 && option.startsWith("--") && option.indexOf('=') < 0;
            (skip ? unknown : result).add(option);
        }
        if (!unknown.isEmpty()) {
            getLog().info("swing2mcp: left out, as Java 8 does not know them: " + join(unknown, " "));
        }
        return result;
    }

    /** The project's OpenJFX jars, without the empty ones that only stand for those of a platform. */
    private List<String> javaFxJars() {
        List<String> jars = new ArrayList<String>();
        for (Artifact artifact : project.getArtifacts()) {
            if ("org.openjfx".equals(artifact.getGroupId()) && artifact.getFile() != null
                    && artifact.getClassifier() != null && artifact.getClassifier().length() > 0) {
                jars.add(artifact.getFile().getPath());
            }
        }
        return jars;
    }

    /** Whether Java would refuse the class with "JavaFX runtime components are missing" on the class path. */
    private boolean extendsApplication(String className, List<String> elements) {
        URLClassLoader loader = null;
        try {
            List<URL> urls = new ArrayList<URL>();
            for (String element : elements) {
                urls.add(new File(element).toURI().toURL());
            }
            loader = new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getSystemClassLoader().getParent());
            Class<?> type = Class.forName(className, false, loader);
            while (type != null && !type.getName().equals("javafx.application.Application")) {
                type = type.getSuperclass();
            }
            return type != null;
        } catch (UnsupportedClassVersionError e) {
            getLog().debug("swing2mcp: Maven runs on an older Java than " + className + " is made for", e);
            return true; // cannot tell; as modules, JavaFX works for other main classes too
        } catch (Exception e) {
            return false; // Java itself will say what is wrong with it
        } catch (LinkageError e) {
            return false;
        } finally {
            if (loader != null) {
                try {
                    loader.close();
                } catch (IOException ignored) {
                    // nothing to do
                }
            }
        }
    }

    /** Options too long for a Windows command line go into a file, which Java 9 and newer read. */
    private List<String> shortened(List<String> options) throws MojoExecutionException {
        if (join(options, " ").length() <= MAX_INLINE_CLASSPATH) {
            return options;
        }
        StringBuilder text = new StringBuilder();
        for (String option : options) {
            text.append('"').append(option.replace("\\", "\\\\")).append("\"\n");
        }
        File file = new File(project.getBuild().getDirectory(), "swing2mcp/java-options.txt");
        file.getParentFile().mkdirs();
        try {
            Files.write(file.toPath(), text.toString().getBytes(Charset.defaultCharset()));
        } catch (IOException e) {
            throw new MojoExecutionException("Cannot write " + file, e);
        }
        return Arrays.asList("@" + file.getAbsolutePath());
    }

    private String classpath(List<String> elements) throws MojoExecutionException {
        String inline = join(elements, File.pathSeparator);
        if (inline.length() <= MAX_INLINE_CLASSPATH) {
            return inline;
        }
        return pathingJar(elements).getAbsolutePath();
    }

    private List<String> extraClassesDirs() throws MojoExecutionException {
        List<String> result = new ArrayList<String>();
        if (classesDirs == null) {
            return result;
        }
        for (String entry : classesDirs.split("[,;]")) {
            if (entry.trim().length() == 0) {
                continue;
            }
            File dir = new File(entry.trim());
            if (!dir.isAbsolute()) {
                dir = new File(project.getBasedir(), entry.trim());
            }
            try {
                dir = dir.getCanonicalFile();
            } catch (IOException e) {
                dir = dir.getAbsoluteFile();
            }
            if (!dir.isDirectory()) {
                throw new MojoExecutionException("swing2mcp.classesDirs: " + dir + " is not a directory. "
                        + "Compile that module first (mvn compile).");
            }
            getLog().info("swing2mcp: classes of " + dir + " come before the jars");
            result.add(dir.getPath());
        }
        return result;
    }

    /** A jar that contains only a manifest whose Class-Path lists the real classpath. */
    private File pathingJar(List<String> elements) throws MojoExecutionException {
        StringBuilder classPath = new StringBuilder();
        for (String element : elements) {
            classPath.append(classPath.length() > 0 ? " " : "").append(new File(element).toURI().toString());
        }
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, classPath.toString());
        File file = new File(project.getBuild().getDirectory(), "swing2mcp/classpath.jar");
        file.getParentFile().mkdirs();
        try {
            new JarOutputStream(new FileOutputStream(file), manifest).close();
        } catch (IOException e) {
            throw new MojoExecutionException("Cannot write " + file, e);
        }
        return file;
    }

    /** Looks for a {@code <mainClass>} in any build plugin configuration (jar, assembly, exec...). */
    private String findMainClass() throws MojoExecutionException {
        for (Plugin plugin : project.getBuildPlugins()) {
            String found = findElement((Xpp3Dom) plugin.getConfiguration(), "mainClass");
            if (found == null) {
                for (org.apache.maven.model.PluginExecution execution : plugin.getExecutions()) {
                    found = findElement((Xpp3Dom) execution.getConfiguration(), "mainClass");
                    if (found != null) {
                        break;
                    }
                }
            }
            if (found != null) {
                getLog().info("swing2mcp: using mainClass " + found + " from " + plugin.getArtifactId());
                return found;
            }
        }
        throw new MojoExecutionException("No main class found. Set it with -Dswing2mcp.mainClass=com.example.Main "
                + "or <mainClass> in the plugin configuration.");
    }

    private static String findElement(Xpp3Dom dom, String name) {
        if (dom == null) {
            return null;
        }
        if (name.equals(dom.getName()) && dom.getValue() != null && dom.getValue().trim().length() > 0) {
            return dom.getValue().trim();
        }
        for (Xpp3Dom child : dom.getChildren()) {
            String found = findElement(child, name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static List<String> split(String value) {
        if (value == null || value.trim().length() == 0) {
            return new ArrayList<String>();
        }
        return Arrays.asList(value.trim().split("\\s+"));
    }

    /** As {@link #split}, but what is in quotes stays together. */
    private static List<String> splitQuoted(String value) {
        List<String> parts = new ArrayList<String>();
        StringBuilder part = null;
        char quote = 0;
        for (char c : (value == null ? "" : value).toCharArray()) {
            if (quote != 0 ? c == quote : c == '"' || c == '\'') {
                quote = quote != 0 ? 0 : c;
                part = part == null ? new StringBuilder() : part;
            } else if (quote == 0 && Character.isWhitespace(c)) {
                if (part != null) {
                    parts.add(part.toString());
                }
                part = null;
            } else {
                part = (part == null ? new StringBuilder() : part).append(c);
            }
        }
        if (part != null) {
            parts.add(part.toString());
        }
        return parts;
    }

    private static String join(List<String> parts, String separator) {
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            sb.append(sb.length() > 0 ? separator : "").append(part);
        }
        return sb.toString();
    }
}
