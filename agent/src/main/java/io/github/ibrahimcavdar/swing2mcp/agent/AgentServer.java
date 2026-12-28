package io.github.ibrahimcavdar.swing2mcp.agent;

import io.github.ibrahimcavdar.swing2mcp.agent.swing.SwingToolkit;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.lang.instrument.Instrumentation;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Tiny HTTP API bound to 127.0.0.1 and protected by a random token. The bridge (MCP
 * server) finds the port and token in a registration file named after the pid.
 *
 *   GET  /ping                         process info and window titles
 *   GET  /snapshot?window&maxRows&expandMenus
 *   GET  /screenshot?ref               PNG
 *   POST /click  ref, button, clickCount, row, col, x, y
 *   POST /hover  ref, row, col, value, x, y, wheel, modifiers   the mouse moves there without pressing
 *   POST /type   ref, text, submit, append, mode (keys | set | os)
 *   POST /select ref, value | index
 *   POST /key    key, ref, mode       real key presses, e.g. Enter, Ctrl+S, "Tab Tab"
 *   POST /expand ref, path, collapse  expand or collapse a tree node
 *   POST /dialog ref, button, text, path   answer a dialog (message box, input, file chooser)
 *   POST /menu   path, ref, context   open a menu path ("File > Open") and click its last item
 *   POST /drag   ref, x, y, row, col, value, header, edge, toRef, toX, toY, toRow, toCol, toValue, at, dx, dy,
 *                steps, durationMs, button, modifiers, mode (auto | mouse | transfer | os), action
 *   (click, type, select, key, menu and drag also take dialog=<button>: answer the dialog the action opens)
 *   GET  /read   ref, start, limit, find, columns, path, depth   rows/items/nodes, paged
 *   GET  /wait?text&gone&timeoutMs
 *   GET  /spring/beans?filter          Spring beans, if a Spring context can be found
 *   POST /spring/open  name            show a window/panel bean directly
 *   POST /reload classesDir, rebuild, refs   apply recompiled classes to the running application
 *   GET  /locate?ref&timeoutMs         the ref and snapshot lines of what a locator finds
 *   GET  /cell?ref&row&col             what one table cell shows; col is an index or a column name
 *
 * Wherever a ref is taken, a locator such as {@code button "Save"} works too: see {@link Locators}.
 */
final class AgentServer {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    static final String TOKEN_HEADER = "X-Swing2mcp-Token";
    private static final long SNAPSHOT_TIMEOUT_MS = 5000;

    private static final java.util.Set<String> ACTIONS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "/click", "/hover", "/type", "/select", "/key", "/expand", "/dialog", "/menu", "/drag", "/spring/open",
            "/reload"));

    private final String token;
    private final Object actionLock = new Object();
    private final RefRegistry refs = new RefRegistry();
    private final Toolkits toolkits = new Toolkits(refs);
    private final SpringSupport spring;
    private final HotReload hotReload;

    private AgentServer(String token, Instrumentation inst) {
        this.token = token;
        toolkits.add(new SwingToolkit(refs));
        this.spring = new SpringSupport(inst, toolkits);
        this.hotReload = new HotReload(inst, refs, toolkits);
    }

    static AgentServer start(AgentOptions options, Instrumentation inst) throws Exception {
        final AgentServer agent = new AgentServer(newToken(), inst);
        agent.toolkits.watchErrors();
        Exchange.Handler handler = new Exchange.Handler() {
            public void handle(Exchange exchange) throws IOException {
                agent.handle(exchange);
            }
        };
        // Without the module jdk.httpserver (a modular application, a small jlink image) a server of our own.
        int port = jdkHttpServer() ? JdkHttp.start(options.port, daemonPool(), handler)
                : SocketHttp.start(options.port, daemonPool(), handler);
        register(options.registrationDir, port, agent.token);
        return agent;
    }

    private static boolean jdkHttpServer() {
        try {
            Class.forName("com.sun.net.httpserver.HttpServer", false, AgentServer.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        } catch (LinkageError e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- HTTP plumbing

    private void handle(Exchange exchange) throws IOException {
        try {
            String supplied = exchange.header(TOKEN_HEADER);
            if (supplied == null || !MessageDigest.isEqual(supplied.getBytes(UTF8), token.getBytes(UTF8))) {
                send(exchange, 401, "text/plain", "invalid token".getBytes(UTF8));
                return;
            }
            Map<String, String> params = params(exchange);
            String path = exchange.path();
            toolkits.begin();
            toolkits.watchErrors();
            // Actions run one at a time: their steps must not interleave on the UI thread
            // (parallel calls could otherwise type into the field another call just focused).
            Object lock = ACTIONS.contains(path) ? actionLock : new Object();
            synchronized (lock) {
                if ("/ping".equals(path)) {
                    text(exchange, 200, ping());
                } else if ("/snapshot".equals(path)) {
                    text(exchange, 200, snapshot(params) + ErrorMonitor.get().takeReport());
                } else if ("/locate".equals(path)) {
                    text(exchange, 200, toolkits.locate(params));
                } else if ("/cell".equals(path)) {
                    text(exchange, 200, cell(params));
                } else if ("/screenshot".equals(path)) {
                    send(exchange, 200, "image/png", screenshot(params));
                } else if ("/click".equals(path)) {
                    action(exchange, toolkits.answering(params, new Callable<Result>() {
                        public Result call() throws Exception {
                            return toolkits.forRequest(params).click(params);
                        }
                    }));
                } else if ("/type".equals(path)) {
                    action(exchange, toolkits.answering(params, new Callable<Result>() {
                        public Result call() throws Exception {
                            return toolkits.forRequest(params).type(params);
                        }
                    }));
                } else if ("/select".equals(path)) {
                    action(exchange, toolkits.answering(params, new Callable<Result>() {
                        public Result call() throws Exception {
                            return toolkits.forRequest(params).select(params);
                        }
                    }));
                } else if ("/hover".equals(path)) {
                    action(exchange, toolkits.forRequest(params).hover(params));
                } else if ("/expand".equals(path)) {
                    action(exchange, toolkits.forRequest(params).expand(params));
                } else if ("/read".equals(path)) {
                    text(exchange, 200, read(params) + ErrorMonitor.get().takeReport());
                } else if ("/key".equals(path)) {
                    action(exchange, toolkits.answering(params, new Callable<Result>() {
                        public Result call() throws Exception {
                            return toolkits.forRequest(params).pressKey(params);
                        }
                    }));
                } else if ("/menu".equals(path)) {
                    action(exchange, toolkits.answering(params, new Callable<Result>() {
                        public Result call() throws Exception {
                            return toolkits.forRequest(params).selectMenu(params);
                        }
                    }));
                } else if ("/drag".equals(path)) {
                    action(exchange, toolkits.answering(params, new Callable<Result>() {
                        public Result call() throws Exception {
                            return toolkits.forDrag(params).drag(params);
                        }
                    }));
                } else if ("/dialog".equals(path)) {
                    action(exchange, toolkits.forRequest(params).handleDialog(params));
                } else if ("/spring/beans".equals(path)) {
                    text(exchange, 200, spring.beans(params.get("filter")));
                } else if ("/spring/open".equals(path)) {
                    text(exchange, 200, afterAction(spring.open(params.get("name"))));
                } else if ("/reload".equals(path)) {
                    text(exchange, 200, afterAction(hotReload.reload(params)));
                } else if ("/wait".equals(path)) {
                    Waited waited = waitFor(params);
                    text(exchange, waited.timedOut ? 400 : 200, waited.text + ErrorMonitor.get().takeReport());
                } else {
                    text(exchange, 404, "unknown endpoint " + path);
                }
            }
        } catch (IllegalArgumentException e) {
            text(exchange, 400, e.getMessage() + ErrorMonitor.get().takeReport());
        } catch (Waiting.BusyException e) {
            text(exchange, 503, e.getMessage() + ErrorMonitor.get().takeReport());
        } catch (Throwable t) {
            text(exchange, 500, t.toString());
        } finally {
            toolkits.end();
            exchange.close();
        }
    }

    private static Map<String, String> params(Exchange exchange) throws IOException {
        Map<String, String> result = new HashMap<String, String>();
        parseForm(exchange.rawQuery(), result);
        if ("POST".equalsIgnoreCase(exchange.method())) {
            parseForm(new String(readAll(exchange.body()), UTF8), result);
        }
        return result;
    }

    private static void parseForm(String form, Map<String, String> into) throws UnsupportedEncodingException {
        if (form == null || form.length() == 0) {
            return;
        }
        for (String pair : form.split("&")) {
            int eq = pair.indexOf('=');
            String key = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), "UTF-8");
            String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
            into.put(key, value);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static void text(Exchange exchange, int status, String body) throws IOException {
        send(exchange, status, "text/plain; charset=utf-8", body.getBytes(UTF8));
    }

    private static void send(Exchange exchange, int status, String type, byte[] body) throws IOException {
        exchange.respond(status, type, body);
    }

    // ---------------------------------------------------------------- endpoints

    private String ping() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("pid=").append(Jvm.pid()).append('\n');
        sb.append("java=").append(System.getProperty("java.version")).append('\n');
        sb.append("command=").append(System.getProperty("sun.java.command", "")).append('\n');
        sb.append("hotReload=").append(hotReload.capability()).append('\n');
        sb.append("windows=").append(toolkits.windowTitles()).append('\n');
        return sb.toString();
    }

    private String snapshot(Map<String, String> params) throws Exception {
        return toolkits.snapshot(params).text;
    }

    private String read(final Map<String, String> params) throws Exception {
        final Toolkit toolkit = toolkits.forRequest(params);
        final Object element = element(params);
        return toolkit.call(new Callable<String>() {
            public String call() {
                return toolkit.read(element, params);
            }
        }, SNAPSHOT_TIMEOUT_MS);
    }

    private String cell(final Map<String, String> params) throws Exception {
        final Toolkit toolkit = toolkits.forRequest(params);
        final Object element = element(params);
        return toolkit.call(new Callable<String>() {
            public String call() {
                return toolkit.cell(element, params);
            }
        }, SNAPSHOT_TIMEOUT_MS);
    }

    /** What the parameter ref, which is required, stands for. */
    private Object element(Map<String, String> params) throws Exception {
        String ref = params.get("ref");
        if (Text.isBlank(ref)) {
            throw new IllegalArgumentException("Missing parameter: ref");
        }
        return toolkits.locators().resolve(ref.trim(), params);
    }

    private byte[] screenshot(Map<String, String> params) throws Exception {
        final Toolkit toolkit = toolkits.forRequest(params);
        final String ref = params.get("ref");
        final Object given = Text.isBlank(ref) ? null : element(params);
        BufferedImage image = toolkit.call(new Callable<BufferedImage>() {
            public BufferedImage call() {
                return toolkit.screenshot(given, ref);
            }
        }, SNAPSHOT_TIMEOUT_MS);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /** Sends an action's result; one that could not be done is an error (400), with the snapshot. */
    private void action(Exchange exchange, Result result) throws IOException {
        text(exchange, result.failed ? 400 : 200, afterAction(result));
    }

    /** The action's message, the exceptions it caused in the application, and the new snapshot. */
    private String afterAction(Result result) {
        String message = result.message + ErrorMonitor.get().takeReport();
        if (!result.settled) {
            return message;
        }
        try {
            toolkits.begin(); // the action may have brought a toolkit into use
            return message + "\n\n" + snapshot(new HashMap<String, String>());
        } catch (Exception e) {
            return message + "\n\n(snapshot failed: " + e.getMessage() + ")";
        }
    }

    /** What wait_for answers: the snapshot, and whether the condition was met in time. */
    private static final class Waited {
        final String text;
        final boolean timedOut;

        Waited(String text, boolean timedOut) {
            this.text = text;
            this.timedOut = timedOut;
        }
    }

    /**
     * Waits until text appears (or disappears with gone=true); without text, until any window is visible.
     * A timeout is reported as an error, with the last snapshot, so a caller cannot take it for success.
     */
    private Waited waitFor(Map<String, String> params) throws Exception {
        String text = params.get("text");
        boolean gone = "true".equalsIgnoreCase(params.get("gone"));
        long timeout = params.get("timeoutMs") == null ? 10000 : Long.parseLong(params.get("timeoutMs"));
        long deadline = System.currentTimeMillis() + timeout;
        String last = null;
        while (true) {
            try {
                toolkits.begin(); // one may come into use while we wait
                Toolkits.Snapshot now = toolkits.snapshot(new HashMap<String, String>());
                last = now.text;
                // Where not everything could be listed, what is not there has not gone.
                boolean ready;
                if (Text.isBlank(text)) {
                    ready = now.listed.length() > 0 && !now.listed.startsWith("(no visible windows)");
                } else if (gone) {
                    ready = now.complete && !now.listed.contains(text);
                } else {
                    ready = now.listed.contains(text);
                }
                if (ready) {
                    return new Waited("Condition met.\n\n" + last, false);
                }
            } catch (Waiting.BusyException busy) {
                // keep waiting; the application is still working
            }
            if (System.currentTimeMillis() >= deadline) {
                return new Waited("Timed out after " + timeout + " ms waiting for "
                        + (Text.isBlank(text) ? "a window" : Text.quote(text) + (gone ? " to disappear" : ""))
                        + ".\n\n" + (last == null ? "(UI thread busy, no snapshot)" : last), true);
            }
            Thread.sleep(250);
        }
    }

    // ---------------------------------------------------------------- registration

    private static void register(File dir, int port, String token) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        final File file = new File(dir, Jvm.pid() + ".properties");
        File tmp = new File(dir, Jvm.pid() + ".tmp");
        Properties props = new Properties();
        props.setProperty("pid", Jvm.pid());
        props.setProperty("port", String.valueOf(port));
        props.setProperty("token", token);
        props.setProperty("java", System.getProperty("java.version"));
        props.setProperty("command", System.getProperty("sun.java.command", ""));
        props.setProperty("started", String.valueOf(System.currentTimeMillis()));
        tmp.delete();
        if (tmp.createNewFile()) {
            // owner-only on POSIX; on Windows the user profile is already private
            tmp.setReadable(false, false);
            tmp.setReadable(true, true);
            tmp.setWritable(false, false);
            tmp.setWritable(true, true);
        }
        FileOutputStream out = new FileOutputStream(tmp);
        try {
            props.store(out, "swing2mcp agent");
        } finally {
            out.close();
        }
        file.delete();
        if (!tmp.renameTo(file)) {
            throw new IOException("cannot write " + file);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            public void run() {
                file.delete();
            }
        }, "swing2mcp-unregister"));
    }

    private static String newToken() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static ExecutorService daemonPool() {
        return Executors.newCachedThreadPool(new ThreadFactory() {
            private int count;

            public synchronized Thread newThread(Runnable r) {
                Thread t = new Thread(r, "swing2mcp-http-" + (++count));
                t.setDaemon(true);
                return t;
            }
        });
    }
}
