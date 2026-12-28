package io.github.ibrahimcavdar.swing2mcp.agent;

import java.io.IOException;
import java.io.InputStream;

/** One request and its answer: all the agent needs of an HTTP server. */
interface Exchange {

    /** Answers requests; runs on a thread of the server's pool and closes the exchange. */
    interface Handler {
        void handle(Exchange exchange) throws IOException;
    }

    /** The first value of a request header, or null. */
    String header(String name);

    String method();

    /** The path, decoded. */
    String path();

    /** The query as sent, or null. */
    String rawQuery();

    InputStream body();

    void respond(int status, String contentType, byte[] body) throws IOException;

    void close();
}
