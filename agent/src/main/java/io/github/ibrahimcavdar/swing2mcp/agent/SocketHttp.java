package io.github.ibrahimcavdar.swing2mcp.agent;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * A small HTTP/1.1 server for a JVM without the module jdk.httpserver: a modular application, or a small
 * jlink image. It serves what the agent's clients send: one request per connection, a body of known length.
 * Head and body are limited in size, and a client that is slow or silent only holds its own thread, for a
 * limited time. Only so many connections may still owe their request: the next one drops the oldest, so
 * that connections that send nothing cannot pile up threads, nor keep the agent's clients out.
 */
final class SocketHttp {

    static final int MAX_HEAD = 32 * 1024;
    static final int MAX_BODY = 16 * 1024 * 1024;
    static final int MAX_UNREAD = 64;
    /** The longest silence, and the longest time for a whole request to arrive. */
    private static final int READ_TIMEOUT_MS = 10000;
    private static final long REQUEST_TIMEOUT_MS = 30000;

    private SocketHttp() {
    }

    /** Starts serving on 127.0.0.1 and returns the port. */
    static int start(int port, final Executor executor, final Exchange.Handler handler) throws IOException {
        final ServerSocket server = new ServerSocket();
        server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
        // Connections whose request head is not in yet, oldest first.
        final Set<Socket> unread = new LinkedHashSet<Socket>();
        Thread acceptor = new Thread(new Runnable() {
            public void run() {
                while (!server.isClosed()) {
                    try {
                        final Socket socket = server.accept();
                        synchronized (unread) {
                            if (unread.size() >= MAX_UNREAD) {
                                Iterator<Socket> oldest = unread.iterator();
                                Socket dropped = oldest.next();
                                oldest.remove();
                                dropped.close();
                            }
                            unread.add(socket);
                        }
                        executor.execute(new Runnable() {
                            public void run() {
                                serve(socket, unread, handler);
                            }
                        });
                    } catch (Throwable e) {
                        // e.g. out of file handles: keep serving, without spinning
                        Waiting.sleep(100);
                    }
                }
            }
        }, "swing2mcp-accept");
        acceptor.setDaemon(true);
        acceptor.start();
        return server.getLocalPort();
    }

    private static void serve(Socket socket, Set<Socket> unread, Exchange.Handler handler) {
        try {
            socket.setSoTimeout(READ_TIMEOUT_MS);
            Timed in = new Timed(new BufferedInputStream(socket.getInputStream()),
                    System.currentTimeMillis() + REQUEST_TIMEOUT_MS);
            OutputStream out = socket.getOutputStream();
            Request request = new Request(socket, out);
            int refused = request.readHead(in);
            done(socket, unread);
            if (refused != 0) {
                request.respond(refused, "text/plain", new byte[0]);
                request.close();
                return;
            }
            handler.handle(request);
        } catch (IOException ignored) {
            // the client went away or never finished its request
        } finally {
            done(socket, unread);
            try {
                socket.close();
            } catch (IOException ignored) {
                // nothing to do
            }
        }
    }

    private static void done(Socket socket, Set<Socket> unread) {
        synchronized (unread) {
            unread.remove(socket);
        }
    }

    /** Reading fails after a deadline, however steadily the bytes trickle in. */
    private static final class Timed extends InputStream {
        private final InputStream in;
        private final long deadline;

        Timed(InputStream in, long deadline) {
            this.in = in;
            this.deadline = deadline;
        }

        private void check() throws IOException {
            if (System.currentTimeMillis() > deadline) {
                throw new IOException("request took too long");
            }
        }

        @Override
        public int read() throws IOException {
            check();
            return in.read();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            check();
            return in.read(b, off, len);
        }
    }

    /** The body: as many bytes as the head announced. */
    private static final class Body extends InputStream {
        private final InputStream in;
        private long left;

        Body(InputStream in, long length) {
            this.in = in;
            this.left = length;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) {
                return -1;
            }
            int n = in.read(b, off, (int) Math.min(len, left));
            if (n < 0) {
                throw new IOException("the request body ended early");
            }
            left -= n;
            return n;
        }
    }

    private static final class Request implements Exchange {
        private final Socket socket;
        private final OutputStream out;
        private final Map<String, String> headers = new HashMap<String, String>();
        private String method;
        private URI target;
        private Body body;
        private boolean closed;

        Request(Socket socket, OutputStream out) {
            this.socket = socket;
            this.out = out;
        }

        /** Returns 0, or the status that refuses the request. */
        int readHead(Timed in) throws IOException {
            int[] left = {MAX_HEAD};
            String first = line(in, left);
            if (first == null) {
                return 431;
            }
            String[] parts = first.split(" ");
            if (parts.length != 3 || !parts[2].startsWith("HTTP/1.") || !parts[1].startsWith("/")) {
                return 400;
            }
            method = parts[0];
            try {
                target = new URI(parts[1]);
            } catch (URISyntaxException e) {
                return 400;
            }
            while (true) {
                String line = line(in, left);
                if (line == null) {
                    return 431;
                }
                if (line.length() == 0) {
                    break;
                }
                int colon = line.indexOf(':');
                if (colon <= 0) {
                    return 400;
                }
                String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                if (!headers.containsKey(name)) {
                    headers.put(name, line.substring(colon + 1).trim());
                }
            }
            if (headers.containsKey("transfer-encoding")) {
                return 411; // only a body of known length
            }
            long length = 0;
            String declared = headers.get("content-length");
            if (declared != null) {
                try {
                    length = Long.parseLong(declared);
                } catch (NumberFormatException e) {
                    return 400;
                }
                if (length < 0) {
                    return 400;
                }
                if (length > MAX_BODY) {
                    return 413;
                }
            }
            body = new Body(in, length);
            if (length > 0 && "100-continue".equalsIgnoreCase(headers.get("expect"))) {
                out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes("US-ASCII"));
                out.flush();
            }
            return 0;
        }

        /** The next line of the head without its end, or null when the head is too long. */
        private static String line(InputStream in, int[] left) throws IOException {
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            while (true) {
                int c = in.read();
                if (c < 0) {
                    throw new IOException("the request ended early");
                }
                if (--left[0] < 0) {
                    return null;
                }
                if (c == '\n') {
                    String text = line.toString("ISO-8859-1");
                    return text.endsWith("\r") ? text.substring(0, text.length() - 1) : text;
                }
                line.write(c);
            }
        }

        public String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }

        public String method() {
            return method;
        }

        public String path() {
            return target.getPath();
        }

        public String rawQuery() {
            return target.getRawQuery();
        }

        public InputStream body() {
            return body;
        }

        public void respond(int status, String contentType, byte[] content) throws IOException {
            String head = "HTTP/1.1 " + status + " " + reason(status) + "\r\nContent-Type: "
                    + contentType + "\r\nContent-Length: " + content.length + "\r\nConnection: close\r\n\r\n";
            out.write(head.getBytes("US-ASCII"));
            out.write(content);
            out.flush();
        }

        private static String reason(int status) {
            switch (status) {
                case 200:
                    return "OK";
                case 400:
                    return "Bad Request";
                case 401:
                    return "Unauthorized";
                case 404:
                    return "Not Found";
                case 503:
                    return "Service Unavailable";
                default:
                    return status < 500 ? "Refused" : "Internal Server Error";
            }
        }

        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                socket.shutdownOutput();
                // Closing with unread input resets the connection, and the client could lose the answer.
                InputStream rest = socket.getInputStream();
                byte[] buffer = new byte[8192];
                long deadline = System.currentTimeMillis() + 1000;
                socket.setSoTimeout(200);
                for (int total = 0, n; total < MAX_BODY && System.currentTimeMillis() < deadline
                        && (n = rest.read(buffer)) >= 0; total += n) {
                    // discard
                }
            } catch (IOException ignored) {
                // the client is gone, or has nothing more to say
            }
        }
    }
}
