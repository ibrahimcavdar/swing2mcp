package io.github.ibrahimcavdar.swing2mcp.agent;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.Executor;

/**
 * The JDK's HTTP server (module jdk.httpserver). The only class that names its types, so that the agent
 * can start without them: see {@link SocketHttp}.
 */
final class JdkHttp {

    private JdkHttp() {
    }

    /** Starts serving on 127.0.0.1 and returns the port. */
    static int start(int port, Executor executor, final Exchange.Handler handler) throws Exception {
        final HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        http.setExecutor(executor);
        http.createContext("/", new HttpHandler() {
            public void handle(HttpExchange exchange) throws IOException {
                handler.handle(new Wrapped(exchange));
            }
        });
        // The dispatcher thread inherits the daemon flag of the thread that starts the
        // server, so start it from a daemon thread: the agent must never keep the JVM alive.
        Thread starter = new Thread(new Runnable() {
            public void run() {
                http.start();
            }
        }, "swing2mcp-start");
        starter.setDaemon(true);
        starter.start();
        starter.join();
        return http.getAddress().getPort();
    }

    private static final class Wrapped implements Exchange {
        private final HttpExchange exchange;

        Wrapped(HttpExchange exchange) {
            this.exchange = exchange;
        }

        public String header(String name) {
            return exchange.getRequestHeaders().getFirst(name);
        }

        public String method() {
            return exchange.getRequestMethod();
        }

        public String path() {
            return exchange.getRequestURI().getPath();
        }

        public String rawQuery() {
            return exchange.getRequestURI().getRawQuery();
        }

        public InputStream body() {
            return exchange.getRequestBody();
        }

        public void respond(int status, String contentType, byte[] body) throws IOException {
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, body.length);
            OutputStream out = exchange.getResponseBody();
            out.write(body);
            out.close();
        }

        public void close() {
            exchange.close();
        }
    }
}
